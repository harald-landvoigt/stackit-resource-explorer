package com.landvoigtit.stackit.resourceexplorer.access;

import com.landvoigtit.stackit.resourceexplorer.config.StackitConstants;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Thread-safe in-memory registry for tracking access statuses and permission failures across
 * STACKIT projects, resource types, and regions.
 *
 * <p>Statuses are stored per project × resource type × region (project-wide services use the
 * {@code global} region). The project × resource-type matrix shown on the Access Status Page
 * aggregates the per-region statuses of each cell: {@code ACCESS_DENIED} wins over
 * {@code ACCESSIBLE}, which wins over {@code SERVICE_NOT_ENABLED}. A service that is only
 * disabled in a single region (e.g. SKE disabled in eu02 but enabled in eu01) therefore does
 * not mark the whole project cell as disabled; the per-region breakdown remains available via
 * {@link ProjectAccessMatrixRowDto#getRegionStatuses()}.
 */
@ApplicationScoped
public class AccessIssueRegistry {

    public static final List<String> STANDARD_RESOURCE_TYPES = List.of(
            StackitConstants.RESOURCE_TYPE_COMPUTE,
            StackitConstants.RESOURCE_TYPE_STORAGE,
            StackitConstants.RESOURCE_TYPE_NETWORK,
            StackitConstants.RESOURCE_TYPE_NETWORK_VPC,
            StackitConstants.RESOURCE_TYPE_VMDISKS,
            StackitConstants.RESOURCE_TYPE_IAM,
            StackitConstants.RESOURCE_TYPE_DNS_ZONE,
            StackitConstants.RESOURCE_TYPE_DATABASE,
            StackitConstants.RESOURCE_TYPE_SKE,
            StackitConstants.RESOURCE_TYPE_BILLING
    );

    private final Map<String, String> projectNames = new ConcurrentHashMap<>();
    /** projectId -> resourceType -> region -> status */
    private final Map<String, Map<String, Map<String, AccessStatus>>> projectStatuses = new ConcurrentHashMap<>();
    /** key: projectId#resourceType#region */
    private final Map<String, AccessIssueRecordDto> activeIssues = new ConcurrentHashMap<>();

    /**
     * Registers a known project name without recording resource-type statuses.
     */
    public void registerProject(final String projectId, final String projectName) {
        if (projectId != null && !projectId.isBlank()) {
            updateProjectName(projectId, projectName);
        }
    }

    /**
     * Records a successful access/scraping attempt for a project, resource type, and region.
     */
    public void recordSuccess(final String projectId, final String projectName, final String resourceType, final String region) {
        if (projectId == null || projectId.isBlank() || resourceType == null) {
            return;
        }
        updateProjectName(projectId, projectName);
        storeStatus(projectId, resourceType, region, AccessStatus.ACCESSIBLE);
        activeIssues.remove(buildKey(projectId, resourceType, region));
    }

    /**
     * Records that a STACKIT service is not enabled for a project/region (e.g. HTTP 403 "Service not enabled").
     * Unlike a permission failure, this is not counted as an active access issue; it is shown as a distinct
     * status in the project access matrix (per region, aggregated per project × resource-type cell).
     */
    public void recordServiceNotEnabled(final String projectId, final String projectName, final String resourceType, final String region) {
        if (projectId == null || projectId.isBlank() || resourceType == null) {
            return;
        }
        updateProjectName(projectId, projectName);
        storeStatus(projectId, resourceType, region, AccessStatus.SERVICE_NOT_ENABLED);
        activeIssues.remove(buildKey(projectId, resourceType, region));
    }

    /**
     * Records an access failure or permission denied issue for a project, resource type, and region.
     */
    public void recordFailure(final String projectId,
                              final String projectName,
                              final String resourceType,
                              final String region,
                              final Integer statusCode,
                              final String errorMessage) {
        if (projectId == null || projectId.isBlank() || resourceType == null) {
            return;
        }
        updateProjectName(projectId, projectName);
        storeStatus(projectId, resourceType, region, AccessStatus.ACCESS_DENIED);

        final String sanitizedError = StackitConstants.cleanErrorMessage(errorMessage);

        final AccessIssueRecordDto issue = AccessIssueRecordDto.builder()
                .projectId(projectId)
                .projectName(resolveDisplayName(projectId, projectName))
                .resourceType(resourceType.toLowerCase())
                .region(StackitConstants.normalizeRegion(region))
                .status(AccessStatus.ACCESS_DENIED)
                .statusCode(statusCode)
                .errorMessage(sanitizedError)
                .lastChecked(Instant.now())
                .build();

        activeIssues.put(buildKey(projectId, resourceType, region), issue);
    }

    /**
     * Generates a consolidated summary report containing counts, matrix rows, and active issues.
     */
    public AccessIssuesSummaryDto getSummary() {
        final List<ProjectAccessMatrixRowDto> matrix = buildMatrixRows();
        final List<AccessIssueRecordDto> issues = activeIssues.values().stream()
                .sorted(Comparator.comparing(AccessIssueRecordDto::getLastChecked, Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());

        final long affectedProjects = matrix.stream().filter(ProjectAccessMatrixRowDto::isHasAccessIssues).count();

        return AccessIssuesSummaryDto.builder()
                .totalIssues(issues.size())
                .totalProjectsChecked(matrix.size())
                .affectedProjectsCount(affectedProjects)
                .matrix(matrix)
                .issues(issues)
                .build();
    }

    /**
     * Clears all recorded statuses and active issues (useful for testing or full scraper reset).
     */
    public void clear() {
        projectNames.clear();
        projectStatuses.clear();
        activeIssues.clear();
    }

    private List<ProjectAccessMatrixRowDto> buildMatrixRows() {
        return projectNames.entrySet().stream()
                .sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                .map(entry -> {
                    final String projectId = entry.getKey();
                    final String projectName = entry.getValue();
                    final Map<String, Map<String, AccessStatus>> byType =
                            projectStatuses.getOrDefault(projectId, Collections.emptyMap());

                    final Map<String, AccessStatus> statuses = new LinkedHashMap<>();
                    final Map<String, Map<String, AccessStatus>> regionStatuses = new LinkedHashMap<>();
                    boolean hasIssues = false;
                    for (final String type : STANDARD_RESOURCE_TYPES) {
                        final Map<String, AccessStatus> regions = byType.getOrDefault(type, Collections.emptyMap());
                        final AccessStatus status = aggregate(regions.values());
                        statuses.put(type, status);
                        if (!regions.isEmpty()) {
                            regionStatuses.put(type, new LinkedHashMap<>(regions));
                        }
                        if (status == AccessStatus.ACCESS_DENIED) {
                            hasIssues = true;
                        }
                    }

                    return ProjectAccessMatrixRowDto.builder()
                            .projectId(projectId)
                            .projectName(projectName)
                            .statuses(statuses)
                            .regionStatuses(regionStatuses)
                            .hasAccessIssues(hasIssues)
                            .build();
                })
                .collect(Collectors.toList());
    }

    /**
     * Aggregates per-region statuses of one project × resource-type cell into a single matrix status:
     * a permission problem in any region wins, then any accessible region, then "not enabled" only if
     * the service is disabled in every recorded region.
     */
    private static AccessStatus aggregate(final Collection<AccessStatus> statuses) {
        if (statuses.contains(AccessStatus.ACCESS_DENIED)) {
            return AccessStatus.ACCESS_DENIED;
        }
        if (statuses.contains(AccessStatus.ACCESSIBLE)) {
            return AccessStatus.ACCESSIBLE;
        }
        if (statuses.contains(AccessStatus.SERVICE_NOT_ENABLED)) {
            return AccessStatus.SERVICE_NOT_ENABLED;
        }
        return AccessStatus.NOT_CHECKED;
    }

    private void storeStatus(final String projectId, final String resourceType, final String region, final AccessStatus status) {
        final String normType = resourceType.toLowerCase();
        final String normRegion = StackitConstants.normalizeRegion(region);
        projectStatuses.computeIfAbsent(projectId, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(normType, k -> new ConcurrentHashMap<>())
                .put(normRegion, status);
    }

    private void updateProjectName(final String projectId, final String projectName) {
        if (projectName != null && !projectName.isBlank()) {
            projectNames.put(projectId, projectName);
        } else {
            projectNames.putIfAbsent(projectId, projectId);
        }
    }

    private String resolveDisplayName(final String projectId, final String projectName) {
        if (projectName != null && !projectName.isBlank()) {
            return projectName;
        }
        return projectNames.getOrDefault(projectId, projectId);
    }

    private String buildKey(final String projectId, final String resourceType, final String region) {
        return projectId + "#" + resourceType.toLowerCase() + "#" + StackitConstants.normalizeRegion(region);
    }
}
