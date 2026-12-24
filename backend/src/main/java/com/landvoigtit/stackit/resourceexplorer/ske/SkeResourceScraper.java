package com.landvoigtit.stackit.resourceexplorer.ske;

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
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Scheduled scraper for discovering and cataloging STACKIT Kubernetes Engine (SKE) clusters
 * across all accessible projects and all configured regions.
 */
@ApplicationScoped
@Slf4j
public class SkeResourceScraper {

    @Inject
    SkeApiClient skeApiClient;

    @Inject
    StackitProjectDiscoveryService projectDiscoveryService;

    @Inject
    StackitResourceRepository repository;

    @Inject
    AccessIssueRegistry accessIssueRegistry;

    @Inject
    StackitSdkConfig sdkConfig;

    @Inject
    Validator validator;

    private final AtomicBoolean isScraping = new AtomicBoolean(false);

    @Scheduled(every = "${stackit.ske.schedule:1h}", delayed = "${stackit.ske.delay:5m}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    public void scrape() {
        if (!isScraping.compareAndSet(false, true)) {
            log.warn("SKE Kubernetes scrape is already running, skipping overlapping execution.");
            return;
        }
        log.info("Starting SKE Kubernetes resources scrape...");
        try {
            final List<Project> projects = projectDiscoveryService.discoverProjects();
            if (projects == null || projects.isEmpty()) {
                log.warn("SKE Kubernetes scrape skipped: No accessible projects found.");
                return;
            }

            final List<String> regions = getEffectiveRegions();
            log.info("Scanning SKE clusters across {} project(s) and regions {}.", projects.size(), regions);

            int totalCataloged = 0;
            for (final Project project : projects) {
                if (project == null || project.getProjectId() == null) {
                    log.warn("Skipping SKE scrape for project with missing projectId: {}",
                            project != null ? project.getName() : "null");
                    continue;
                }
                totalCataloged += scrapeProjectSafely(project, regions);
            }
            log.info("SKE Kubernetes resources scrape completed: cataloged {} cluster(s) across {} project(s).",
                    totalCataloged, projects.size());
        } catch (final Exception e) {
            log.error("Failed to scrape SKE Kubernetes resources", e);
        } finally {
            isScraping.set(false);
        }
    }

    private static class ScrapeContext {
        boolean succeeded = true;
        final Set<String> accessibleRegions = new LinkedHashSet<>();
        final Set<String> disabledRegions = new LinkedHashSet<>();
        final Map<String, String> deniedRegions = new LinkedHashMap<>();
        final Map<String, Integer> deniedStatusCodes = new LinkedHashMap<>();
    }

    private int scrapeProjectSafely(final Project project, final List<String> regions) {
        final String projectIdStr = project.getProjectId().toString();
        try {
            final List<String> currentResourceIds = new ArrayList<>();
            final boolean success = scrapeProjectClusters(project, regions, currentResourceIds);
            if (success) {
                repository.softDeleteMissing(StackitConstants.RESOURCE_TYPE_SKE, projectIdStr, currentResourceIds);
            }
            return currentResourceIds.size();
        } catch (final Exception e) {
            log.error("Unexpected error scraping SKE clusters for project {} ({}): {}",
                    projectIdStr, project.getName(), StackitConstants.cleanErrorMessage(e), e);
            return 0;
        }
    }

    private boolean scrapeProjectClusters(final Project project,
                                          final List<String> regions,
                                          final List<String> currentResourceIds) {
        final String projectIdStr = project.getProjectId().toString();
        log.info("Scraping SKE clusters for project {} ({}) across regions {}",
                projectIdStr, project.getName(), regions);
        final ScrapeContext context = new ScrapeContext();
        final Map<String, String> vpcNamesMap = buildVpcNamesMap(projectIdStr);

        for (final String region : regions) {
            scrapeRegionClusters(projectIdStr, region, vpcNamesMap, currentResourceIds, context);
        }

        recordAccessResult(projectIdStr, project.getName(), context);
        return context.succeeded;
    }

    private void scrapeRegionClusters(final String projectIdStr,
                                      final String region,
                                      final Map<String, String> vpcNamesMap,
                                      final List<String> currentResourceIds,
                                      final ScrapeContext context) {
        try {
            context.accessibleRegions.add(region);
            final List<Map<String, Object>> clusters = skeApiClient.listClusters(projectIdStr, region);
            if (clusters == null || clusters.isEmpty()) {
                return;
            }
            log.info("Discovered {} SKE cluster(s) in project {} / region {}", clusters.size(), projectIdStr, region);
            for (final Map<String, Object> clusterJson : clusters) {
                processClusterJson(clusterJson, projectIdStr, region, vpcNamesMap, currentResourceIds);
            }
        } catch (final Exception e) {
            handleRegionError(projectIdStr, region, e, context);
        }
    }

    private void processClusterJson(final Map<String, Object> clusterJson,
                                    final String projectIdStr,
                                    final String region,
                                    final Map<String, String> vpcNamesMap,
                                    final List<String> currentResourceIds) {
        if (clusterJson == null) {
            return;
        }
        final SkeClusterResourceDto dto = SkeResourceMapper.mapToDto(clusterJson);
        if (dto == null) {
            return;
        }
        if (dto.getNetworkId() != null) {
            dto.setMatchedVpcName(vpcNamesMap.get(dto.getNetworkId()));
        }
        if (validator != null && !validator.validate(dto).isEmpty()) {
            log.warn("Invalid SKE Cluster DTO in project {} / region {}: {}", projectIdStr, region, dto.getName());
            return;
        }

        final StackitEntity entity = SkeResourceMapper.mapToEntity(dto, projectIdStr, region);
        if (entity == null || entity.getResourceId() == null) {
            return;
        }
        if (validator != null && !validator.validate(entity).isEmpty()) {
            log.warn("Invalid SKE Entity for resourceId: {}", entity.getResourceId());
            return;
        }

        repository.persistOrUpdate(entity);
        currentResourceIds.add(entity.getResourceId());
    }

    private Map<String, String> buildVpcNamesMap(final String projectIdStr) {
        try {
            final List<StackitEntity> vpcs = repository.list(
                    "type = ?1 and projectId = ?2 and deletedAt is null",
                    StackitConstants.RESOURCE_TYPE_NETWORK_VPC,
                    projectIdStr
            );
            if (vpcs == null || vpcs.isEmpty()) {
                return Collections.emptyMap();
            }
            final Map<String, String> map = new HashMap<>();
            for (final StackitEntity vpc : vpcs) {
                if (vpc.getName() == null || vpc.getName().isBlank()) {
                    continue;
                }
                if (vpc.getResourceId() != null) {
                    map.put(vpc.getResourceId(), vpc.getName());
                }
                if (vpc.getId() != null) {
                    map.put(vpc.getId().toString(), vpc.getName());
                }
            }
            return map;
        } catch (final Exception e) {
            log.warn("Could not query VPC entities for SKE cross-referencing in project {}: {}",
                    projectIdStr, e.getMessage());
            return Collections.emptyMap();
        }
    }

    private void handleRegionError(final String projectIdStr,
                                   final String region,
                                   final Exception e,
                                   final ScrapeContext context) {
        final String rawMsg = e.getMessage() != null ? e.getMessage() : "";
        final String cleanMsg = StackitConstants.cleanErrorMessage(e);

        context.accessibleRegions.remove(region);
        if (StackitConstants.isServiceDisabled(e)) {
            log.info("SKE service disabled in project {} / region {}: {}", projectIdStr, region, cleanMsg);
            context.disabledRegions.add(region);
        } else if (StackitConstants.isPermissionIssue(e)) {
            log.warn("Permission denied for SKE service in project {} / region {}: {}", projectIdStr, region, cleanMsg);
            context.succeeded = false;
            context.deniedRegions.put(region, cleanMsg);
            context.deniedStatusCodes.put(region, extractStatusCode(rawMsg, 403));
        } else if (e instanceof SkeApiClient.TruncatedListingException) {
            log.warn("SKE cluster listing truncated in project {} / region {}; skipping soft-delete: {}",
                    projectIdStr, region, cleanMsg);
            context.succeeded = false;
        } else {
            log.error("Error scraping SKE service in project {} / region {}: {}", projectIdStr, region, cleanMsg, e);
            context.succeeded = false;
        }
    }

    private void recordAccessResult(final String projectIdStr,
                                    final String projectName,
                                    final ScrapeContext context) {
        if (accessIssueRegistry == null) {
            return;
        }
        for (final String region : context.accessibleRegions) {
            accessIssueRegistry.recordSuccess(
                    projectIdStr,
                    projectName,
                    StackitConstants.RESOURCE_TYPE_SKE,
                    region
            );
        }
        for (final String region : context.disabledRegions) {
            accessIssueRegistry.recordServiceNotEnabled(
                    projectIdStr,
                    projectName,
                    StackitConstants.RESOURCE_TYPE_SKE,
                    region
            );
        }
        context.deniedRegions.forEach((region, msg) -> accessIssueRegistry.recordFailure(
                projectIdStr,
                projectName,
                StackitConstants.RESOURCE_TYPE_SKE,
                region,
                context.deniedStatusCodes.getOrDefault(region, 403),
                msg
        ));
    }

    private List<String> getEffectiveRegions() {
        if (sdkConfig != null && sdkConfig.getRegions() != null && !sdkConfig.getRegions().isEmpty()) {
            return sdkConfig.getRegions();
        }
        return StackitConstants.DEFAULT_REGIONS;
    }

    private Integer extractStatusCode(final String msg, final int defaultCode) {
        if (msg != null && msg.contains("401")) {
            return 401;
        }
        if (msg != null && msg.contains("403")) {
            return 403;
        }
        return defaultCode;
    }
}
