package com.landvoigtit.stackit.resourceexplorer.network;

import cloud.stackit.sdk.iaas.v2api.api.IaasApi;
import cloud.stackit.sdk.iaas.v2api.model.Network;
import cloud.stackit.sdk.iaas.v2api.model.NetworkListResponse;
import cloud.stackit.sdk.resourcemanager.v0api.model.Project;
import com.landvoigtit.stackit.resourceexplorer.StackitProjectDiscoveryService;
import com.landvoigtit.stackit.resourceexplorer.access.AccessIssueRegistry;
import com.landvoigtit.stackit.resourceexplorer.config.StackitConstants;
import com.landvoigtit.stackit.resourceexplorer.config.StackitSdkConfig;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitEntity;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitResourceRepository;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;

@ApplicationScoped
@Slf4j
public class NetworkVpcResourceScraper {

    @Inject
    IaasApi iaasApi;

    @Inject
    StackitProjectDiscoveryService projectDiscoveryService;

    @Inject
    StackitResourceRepository repository;

    @Inject
    Validator validator;

    @Inject
    StackitSdkConfig sdkConfig;

    @Inject
    AccessIssueRegistry accessIssueRegistry;

    private final AtomicBoolean isScraping = new AtomicBoolean(false);

    @Scheduled(every = "${stackit.network-vpc.schedule:1h}", delayed = "${stackit.network-vpc.delay:2m}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    public void scrape() {
        if (!isScraping.compareAndSet(false, true)) {
            log.warn("Network VPC scrape is already running, skipping overlapping execution.");
            return;
        }
        log.info("Starting Network VPC resource scrape...");
        try {
            final List<Project> projects = projectDiscoveryService.discoverProjects();
            if (projects == null || projects.isEmpty()) {
                log.warn("Network VPC resource scrape skipped: No accessible projects found.");
                return;
            }

            for (final Project project : projects) {
                if (project.getProjectId() == null) {
                    continue;
                }
                final String projectIdStr = project.getProjectId().toString();
                final List<String> currentResourceIds = new ArrayList<>();
                final boolean success = scrapeProjectNetworks(project, currentResourceIds);

                if (success) {
                    repository.softDeleteMissing(StackitConstants.RESOURCE_TYPE_NETWORK_VPC, projectIdStr, currentResourceIds);
                }
            }
            log.info("Network VPC resource scrape completed successfully.");
        } catch (final Exception e) {
            log.error("Failed to scrape Network VPC resources", e);
        } finally {
            isScraping.set(false);
        }
    }

    private static class ScrapeContext {
        boolean allRegionsSucceeded = true;
        final Set<String> accessibleRegions = new LinkedHashSet<>();
        final Set<String> disabledRegions = new LinkedHashSet<>();
        final Map<String, String> deniedRegions = new LinkedHashMap<>();
    }

    private boolean scrapeProjectNetworks(final Project project, final List<String> currentResourceIds) {
        final String projectIdStr = project.getProjectId().toString();
        final List<String> regions = resolveRegions();
        final ScrapeContext context = new ScrapeContext();

        for (final String region : regions) {
            scrapeRegionNetworks(project, region, currentResourceIds, context);
        }

        recordAccessResults(projectIdStr, project.getName(), context);
        return context.allRegionsSucceeded;
    }

    private List<String> resolveRegions() {
        if (sdkConfig != null && sdkConfig.getRegions() != null && !sdkConfig.getRegions().isEmpty()) {
            return sdkConfig.getRegions();
        }
        return StackitConstants.DEFAULT_REGIONS;
    }

    private void scrapeRegionNetworks(
            final Project project,
            final String region,
            final List<String> currentResourceIds,
            final ScrapeContext context) {
        final String projectIdStr = project.getProjectId().toString();
        try {
            context.accessibleRegions.add(region);
            final NetworkListResponse response = iaasApi.listNetworks(project.getProjectId(), region, null);
            if (response == null || response.getItems() == null) {
                return;
            }
            for (final Network network : response.getItems()) {
                processNetwork(network, region, projectIdStr, currentResourceIds);
            }
        } catch (final Exception e) {
            handleRegionError(projectIdStr, region, e, context);
        }
    }

    private void processNetwork(
            final Network network,
            final String region,
            final String projectIdStr,
            final List<String> currentResourceIds) {
        final NetworkVpcResourceDto dto = NetworkVpcResourceMapper.mapToDto(network);
        if (dto.getRegion() == null || dto.getRegion().isBlank()) {
            dto.setRegion(region);
        }
        if (!validator.validate(dto).isEmpty()) {
            log.warn("Invalid Network VPC DTO: {}", dto.getNetworkId());
            return;
        }
        final StackitEntity entity = NetworkVpcResourceMapper.mapToEntity(dto);
        entity.setProjectId(projectIdStr);
        repository.persistOrUpdate(entity);
        currentResourceIds.add(entity.getResourceId());
    }

    private void handleRegionError(
            final String projectIdStr,
            final String region,
            final Exception e,
            final ScrapeContext context) {
        final String cleanedMsg = StackitConstants.cleanErrorMessage(e);
        context.accessibleRegions.remove(region);
        if (StackitConstants.isServiceDisabled(e)) {
            log.debug("Network VPC not enabled for project {} in region {}: {}", projectIdStr, region, cleanedMsg);
            context.disabledRegions.add(region);
        } else if (StackitConstants.isPermissionIssue(e)) {
            log.warn("Permission denied accessing Network VPC resources for project {} in region {}: {}", projectIdStr, region, cleanedMsg);
            context.allRegionsSucceeded = false;
            context.deniedRegions.put(region, cleanedMsg);
        } else {
            log.warn("Failed to scrape Network VPC resources for project {} in region {}: {}", projectIdStr, region, cleanedMsg);
            context.allRegionsSucceeded = false;
        }
    }

    private void recordAccessResults(
            final String projectIdStr,
            final String projectName,
            final ScrapeContext context) {
        if (accessIssueRegistry == null) {
            return;
        }
        for (final String region : context.accessibleRegions) {
            accessIssueRegistry.recordSuccess(projectIdStr, projectName, StackitConstants.RESOURCE_TYPE_NETWORK_VPC, region);
        }
        for (final String region : context.disabledRegions) {
            accessIssueRegistry.recordServiceNotEnabled(projectIdStr, projectName, StackitConstants.RESOURCE_TYPE_NETWORK_VPC, region);
        }
        context.deniedRegions.forEach((region, msg) -> accessIssueRegistry.recordFailure(
                projectIdStr, projectName, StackitConstants.RESOURCE_TYPE_NETWORK_VPC, region, 403, msg));
    }
}
