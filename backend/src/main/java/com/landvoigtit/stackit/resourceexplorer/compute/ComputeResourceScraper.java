package com.landvoigtit.stackit.resourceexplorer.compute;

import cloud.stackit.sdk.iaas.v1api.api.IaasApi;
import cloud.stackit.sdk.iaas.v1api.model.Server;
import cloud.stackit.sdk.iaas.v1api.model.ServerListResponse;
import cloud.stackit.sdk.resourcemanager.v0api.api.ResourceManagerApi;
import cloud.stackit.sdk.resourcemanager.v0api.model.Project;
import cloud.stackit.sdk.resourcemanager.v0api.model.ListProjectsResponse;
import com.landvoigtit.stackit.resourceexplorer.config.StackitConstants;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitEntity;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitResourceRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;
import io.quarkus.scheduler.Scheduled;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import java.util.Optional;

@ApplicationScoped
@Slf4j
public class ComputeResourceScraper {

    @Inject
    IaasApi iaasApi;

    @Inject
    com.landvoigtit.stackit.resourceexplorer.StackitProjectDiscoveryService projectDiscoveryService;

    @Inject
    StackitResourceRepository repository;

    @Inject
    Validator validator;

    @Inject
    com.landvoigtit.stackit.resourceexplorer.config.StackitSdkConfig sdkConfig;

    @Inject
    com.landvoigtit.stackit.resourceexplorer.access.AccessIssueRegistry accessIssueRegistry;

    private final AtomicBoolean isScraping = new AtomicBoolean(false);

    @Scheduled(every = "${stackit.compute.schedule:1h}", delayed = "${stackit.compute.delay:0s}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    public void scrape() {
        if (!isScraping.compareAndSet(false, true)) {
            log.warn("Compute scrape is already running, skipping overlapping execution.");
            return;
        }
        log.info("Starting Compute resource scrape...");
        try {
            final List<Project> projects = projectDiscoveryService.discoverProjects();
            if (projects == null || projects.isEmpty()) {
                log.warn("Compute resource scrape skipped: No accessible projects found.");
                return;
            }

            for (final Project project : projects) {
                if (project.getProjectId() == null) {
                    continue;
                }
                final String projectIdStr = project.getProjectId().toString();
                final List<String> currentResourceIds = new ArrayList<>();
                final boolean success = scrapeProjectCompute(project, currentResourceIds);

                if (success) {
                    repository.softDeleteMissing(StackitConstants.RESOURCE_TYPE_COMPUTE, projectIdStr, currentResourceIds);
                }
            }
            log.info("Compute resource scrape completed successfully.");
        } catch (final Exception e) {
            log.error("Failed to scrape Compute resources", e);
        } finally {
            isScraping.set(false);
        }
    }

    private boolean scrapeProjectCompute(final Project project, final List<String> currentResourceIds) {
        final String projectIdStr = project.getProjectId().toString();
        final String projectName = project.getName();
        final List<String> regions = sdkConfig != null ? sdkConfig.getRegions() : StackitConstants.DEFAULT_REGIONS;
        boolean allRegionsSucceeded = true;
        final Set<String> accessibleRegions = new LinkedHashSet<>();
        final Set<String> disabledRegions = new LinkedHashSet<>();
        final Map<String, String> deniedRegions = new LinkedHashMap<>();

        for (final String region : regions) {
            try {
                accessibleRegions.add(region);
                final IaasApi regionalApi = sdkConfig != null ? sdkConfig.iaasApiForRegion(region, iaasApi) : iaasApi;
                final ServerListResponse serverListResponse = regionalApi.listServers(project.getProjectId(), true, null);
                if (serverListResponse == null || serverListResponse.getItems() == null) {
                    continue;
                }
                for (final Server server : serverListResponse.getItems()) {
                    final ComputeResourceDto dto = ComputeResourceMapper.mapToDto(server);
                    if (validator.validate(dto).isEmpty()) {
                        final StackitEntity entity = ComputeResourceMapper.mapToEntity(dto);
                        entity.setProjectId(projectIdStr);
                        if (region != null && !region.isBlank()) {
                            entity.setRegion(StackitConstants.normalizeRegion(region));
                        }
                        repository.persistOrUpdate(entity);
                        currentResourceIds.add(entity.getResourceId());
                    } else {
                        log.warn("Invalid Server DTO: {}", dto.getServerId());
                    }
                }
            } catch (final Exception e) {
                final String cleanedMsg = StackitConstants.cleanErrorMessage(e);
                accessibleRegions.remove(region);
                if (StackitConstants.isServiceDisabled(e)) {
                    log.debug("Compute not enabled for project {} in region {}: {}", projectIdStr, region, cleanedMsg);
                    disabledRegions.add(region);
                } else if (StackitConstants.isPermissionIssue(e)) {
                    log.warn("Permission denied accessing Compute resources for project {} in region {}: {}", projectIdStr, region, cleanedMsg);
                    allRegionsSucceeded = false;
                    deniedRegions.put(region, cleanedMsg);
                } else {
                    log.warn("Failed to scrape Compute resources for project {} in region {}: {}", projectIdStr, region, cleanedMsg);
                    allRegionsSucceeded = false;
                }
            }
        }

        recordAccessResults(projectIdStr, projectName, accessibleRegions, disabledRegions, deniedRegions);
        return allRegionsSucceeded;
    }

    private void recordAccessResults(final String projectIdStr,
                                     final String projectName,
                                     final Set<String> accessibleRegions,
                                     final Set<String> disabledRegions,
                                     final Map<String, String> deniedRegions) {
        if (accessIssueRegistry == null) {
            return;
        }
        for (final String region : accessibleRegions) {
            accessIssueRegistry.recordSuccess(projectIdStr, projectName, StackitConstants.RESOURCE_TYPE_COMPUTE, region);
        }
        for (final String region : disabledRegions) {
            accessIssueRegistry.recordServiceNotEnabled(projectIdStr, projectName, StackitConstants.RESOURCE_TYPE_COMPUTE, region);
        }
        deniedRegions.forEach((region, msg) -> accessIssueRegistry.recordFailure(
                projectIdStr, projectName, StackitConstants.RESOURCE_TYPE_COMPUTE, region, 403, msg));
    }
}
