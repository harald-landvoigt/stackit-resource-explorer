package com.landvoigtit.stackit.resourceexplorer.network;

import cloud.stackit.sdk.iaas.v1api.api.IaasApi;
import cloud.stackit.sdk.iaas.v1api.model.Network;
import cloud.stackit.sdk.iaas.v1api.model.NetworkListResponse;
import cloud.stackit.sdk.resourcemanager.v0api.model.Project;
import com.landvoigtit.stackit.resourceexplorer.StackitProjectDiscoveryService;
import com.landvoigtit.stackit.resourceexplorer.config.StackitConstants;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitEntity;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitResourceRepository;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.List;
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
    com.landvoigtit.stackit.resourceexplorer.config.StackitSdkConfig sdkConfig;

    @Inject
    com.landvoigtit.stackit.resourceexplorer.access.AccessIssueRegistry accessIssueRegistry;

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

    private boolean scrapeProjectNetworks(final Project project, final List<String> currentResourceIds) {
        final String projectIdStr = project.getProjectId().toString();
        final String projectName = project.getName();
        final List<String> regions = sdkConfig != null ? sdkConfig.getRegions() : StackitConstants.DEFAULT_REGIONS;
        boolean allRegionsSucceeded = true;
        boolean permissionDenied = false;
        String permissionDeniedMsg = null;
        String permissionDeniedRegion = null;
        boolean serviceNotEnabled = false;
        String serviceNotEnabledRegion = null;

        for (final String region : regions) {
            try {
                final IaasApi regionalApi = sdkConfig != null ? sdkConfig.iaasApiForRegion(region, iaasApi) : iaasApi;
                final NetworkListResponse response = regionalApi.listNetworks(project.getProjectId(), null);
                if (response == null || response.getItems() == null) {
                    continue;
                }

                for (final Network network : response.getItems()) {
                    final NetworkVpcResourceDto dto = NetworkVpcResourceMapper.mapToDto(network);
                    if (dto.getRegion() == null || dto.getRegion().isBlank()) {
                        dto.setRegion(region);
                    }
                    if (validator.validate(dto).isEmpty()) {
                        final StackitEntity entity = NetworkVpcResourceMapper.mapToEntity(dto);
                        entity.setProjectId(projectIdStr);
                        repository.persistOrUpdate(entity);
                        currentResourceIds.add(entity.getResourceId());
                    } else {
                        log.warn("Invalid Network VPC DTO: {}", dto.getNetworkId());
                    }
                }
            } catch (final Exception e) {
                final String cleanedMsg = StackitConstants.cleanErrorMessage(e);
                if (StackitConstants.isServiceDisabled(e)) {
                    log.debug("Network VPC not enabled for project {} in region {}: {}", projectIdStr, region, cleanedMsg);
                    serviceNotEnabled = true;
                    serviceNotEnabledRegion = region;
                } else if (StackitConstants.isPermissionIssue(e)) {
                    log.warn("Permission denied accessing Network VPC resources for project {} in region {}: {}", projectIdStr, region, cleanedMsg);
                    permissionDenied = true;
                    permissionDeniedMsg = cleanedMsg;
                    permissionDeniedRegion = region;
                    allRegionsSucceeded = false;
                } else {
                    log.warn("Failed to scrape Network VPC resources for project {} in region {}: {}", projectIdStr, region, cleanedMsg);
                    allRegionsSucceeded = false;
                }
            }
        }

        if (accessIssueRegistry != null) {
            if (permissionDenied) {
                accessIssueRegistry.recordFailure(projectIdStr, projectName, StackitConstants.RESOURCE_TYPE_NETWORK_VPC, permissionDeniedRegion, 403, permissionDeniedMsg);
            } else if (serviceNotEnabled) {
                accessIssueRegistry.recordServiceNotEnabled(projectIdStr, projectName, StackitConstants.RESOURCE_TYPE_NETWORK_VPC, serviceNotEnabledRegion);
            } else if (allRegionsSucceeded) {
                accessIssueRegistry.recordSuccess(projectIdStr, projectName, StackitConstants.RESOURCE_TYPE_NETWORK_VPC, null);
            }
        }

        return allRegionsSucceeded;
    }
}
