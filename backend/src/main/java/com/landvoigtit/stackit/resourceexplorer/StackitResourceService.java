package com.landvoigtit.stackit.resourceexplorer;

import com.landvoigtit.stackit.resourceexplorer.config.StackitConstants;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitEntity;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitResourceRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@ApplicationScoped
public class StackitResourceService {

    private final StackitResourceRepository repository;
    private final Validator validator;
    private final StackitProjectDiscoveryService projectDiscoveryService;
    private final com.landvoigtit.stackit.resourceexplorer.billing.BillingResourceScraper billingScraper;
    private final com.landvoigtit.stackit.resourceexplorer.access.AccessIssueRegistry accessIssueRegistry;

    public StackitResourceService(
            final StackitResourceRepository repository,
            final Validator validator,
            final StackitProjectDiscoveryService projectDiscoveryService,
            final com.landvoigtit.stackit.resourceexplorer.billing.BillingResourceScraper billingScraper) {
        this(repository, validator, projectDiscoveryService, billingScraper, null);
    }

    @Inject
    public StackitResourceService(
            final StackitResourceRepository repository,
            final Validator validator,
            final StackitProjectDiscoveryService projectDiscoveryService,
            final com.landvoigtit.stackit.resourceexplorer.billing.BillingResourceScraper billingScraper,
            final com.landvoigtit.stackit.resourceexplorer.access.AccessIssueRegistry accessIssueRegistry) {
        this.repository = repository;
        this.validator = validator;
        this.projectDiscoveryService = projectDiscoveryService;
        this.billingScraper = billingScraper;
        this.accessIssueRegistry = accessIssueRegistry;
    }

    public final StackitEntity mapToEntity(final StackitResourceDto dto) {
        if (dto == null) {
            return null;
        }
        final StackitEntity entity = new StackitEntity();
        if (dto.getId() != null) {
            entity.setId(UUID.fromString(dto.getId()));
        }
        entity.setResourceId(dto.getResourceId());
        entity.setName(dto.getName());
        entity.setType(dto.getType());
        entity.setStatus(dto.getStatus());
        entity.setRegion(dto.getRegion());
        entity.setProjectId(dto.getProjectId());
        if (dto.getCreatedAt() != null) {
            entity.setCreatedAt(dto.getCreatedAt().toInstant());
        }
        if (dto.getUpdatedAt() != null) {
            entity.setUpdatedAt(dto.getUpdatedAt().toInstant());
        }
        if (dto.getDeletedAt() != null) {
            entity.setDeletedAt(dto.getDeletedAt().toInstant());
        }
        entity.setTags(dto.getTags());
        entity.setData(dto.getData());
        return entity;
    }

    public final StackitResourceDto mapToDto(final StackitEntity entity) {
        if (entity == null) {
            return null;
        }
        final StackitResourceDto dto = new StackitResourceDto();
        if (entity.getId() != null) {
            dto.setId(entity.getId().toString());
        }
        dto.setResourceId(entity.getResourceId());
        dto.setName(entity.getName());
        dto.setType(entity.getType());
        dto.setStatus(entity.getDeletedAt() != null ? StackitConstants.STATUS_DELETED : entity.getStatus());
        dto.setRegion(StackitConstants.normalizeRegion(entity.getRegion()));
        dto.setProjectId(entity.getProjectId());
        if (projectDiscoveryService != null && entity.getProjectId() != null) {
            final java.util.Map<String, String> projectNames = projectDiscoveryService.getProjectNamesMap();
            if (projectNames != null) {
                final String pName = projectNames.get(entity.getProjectId());
                if (pName != null && !pName.isBlank()) {
                    dto.setProjectName(pName);
                }
            }
        }
        if (entity.getCreatedAt() != null) {
            dto.setCreatedAt(entity.getCreatedAt().atOffset(ZoneOffset.UTC));
        }
        if (entity.getUpdatedAt() != null) {
            dto.setUpdatedAt(entity.getUpdatedAt().atOffset(ZoneOffset.UTC));
        }
        if (entity.getDeletedAt() != null) {
            dto.setDeletedAt(entity.getDeletedAt().atOffset(ZoneOffset.UTC));
        }
        dto.setTags(entity.getTags());
        if (entity.getData() != null) {
            final java.util.Map<String, Object> data = new java.util.LinkedHashMap<>(entity.getData());
            if (entity.getDeletedAt() != null) {
                if (data.containsKey("status")) {
                    data.put("status", "deleted");
                }
                if (data.containsKey("state")) {
                    data.put("state", "deleted");
                }
            }
            dto.setData(data);
        } else {
            dto.setData(null);
        }
        return dto;
    }

    public final void validate(final StackitResourceDto dto) {
        if (dto == null) {
            throw new IllegalArgumentException("DTO cannot be null");
        }
        final Set<ConstraintViolation<StackitResourceDto>> violations = validator.validate(dto);
        if (!violations.isEmpty()) {
            final String message = violations.stream()
                    .map(ConstraintViolation::getMessage)
                    .collect(Collectors.joining(", "));
            throw new IllegalArgumentException(message);
        }
    }

    public final StackitResourceDto findById(final String id) {
        try {
            final UUID uuid = UUID.fromString(id);
            final StackitEntity entity = repository.findById(uuid);
            return mapToDto(entity);
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }

    public final ResourceSearchResultDto searchResources(final String query) {
        String effectiveQuery = query;
        if (query != null && !query.isBlank() && projectDiscoveryService != null) {
            final java.util.Map<String, String> projectNames = projectDiscoveryService.getProjectNamesMap();
            if (projectNames != null) {
                final String trimmedQuery = query.trim();
                for (final java.util.Map.Entry<String, String> entry : projectNames.entrySet()) {
                    if (entry.getValue() != null && entry.getValue().equalsIgnoreCase(trimmedQuery)) {
                        // User searched for an exact project name (e.g., "sandbox-1"), resolve to project UUID
                        effectiveQuery = entry.getKey();
                        break;
                    }
                }
            }
        }

        final List<StackitEntity> list = repository.search(effectiveQuery, 100);
        final List<StackitResourceDto> resourceDtos = list.stream()
                .map(this::mapToDto)
                .collect(Collectors.toList());

        final StackitResourceRepository.AggregationsResult allAggs = repository.aggregateAll(effectiveQuery, false);

        final List<AggregationItemDto> rawTypeAggs = allAggs.byType();
        final java.util.Map<String, Long> consolidatedTypes = new java.util.LinkedHashMap<>();
        for (final AggregationItemDto agg : rawTypeAggs) {
            final String formattedLabel = formatTypeLabel(agg.getKey());
            consolidatedTypes.put(formattedLabel, consolidatedTypes.getOrDefault(formattedLabel, 0L) + agg.getCount());
        }
        final List<AggregationItemDto> formattedTypeAggs = consolidatedTypes.entrySet().stream()
                .map(e -> new AggregationItemDto(e.getKey(), e.getValue()))
                .collect(Collectors.toList());

        final List<AggregationItemDto> rawRegionAggs = allAggs.byRegion();
        final java.util.Map<String, AggregationItemDto> consolidatedRegions = new java.util.LinkedHashMap<>();
        if (rawRegionAggs != null) {
            for (final AggregationItemDto agg : rawRegionAggs) {
                final String norm = StackitConstants.normalizeRegion(agg.getKey());
                final String label = formatRegionLabel(norm);
                if (consolidatedRegions.containsKey(label)) {
                    final AggregationItemDto existing = consolidatedRegions.get(label);
                    existing.setCount(existing.getCount() + agg.getCount());
                } else {
                    consolidatedRegions.put(label, new AggregationItemDto(label, agg.getCount(), norm));
                }
            }
        }
        final List<AggregationItemDto> regionAggs = new java.util.ArrayList<>(consolidatedRegions.values());
        final List<AggregationItemDto> statusAggs = allAggs.byStatus();

        // Project aggregations
        final List<AggregationItemDto> rawProjectAggs = allAggs.byProject();
        final java.util.Map<String, String> projectNames = projectDiscoveryService != null
                ? projectDiscoveryService.getProjectNamesMap()
                : java.util.Collections.emptyMap();

        final List<AggregationItemDto> projectAggs = new java.util.ArrayList<>();
        if (rawProjectAggs != null) {
            for (final AggregationItemDto agg : rawProjectAggs) {
                final String rawKey = agg.getKey();
                String displayName = rawKey;
                if (!"Global / No Project".equalsIgnoreCase(rawKey) && projectNames.containsKey(rawKey)) {
                    displayName = projectNames.get(rawKey);
                }
                projectAggs.add(new AggregationItemDto(displayName, agg.getCount(), rawKey));
            }
        }

        final long totalCount = formattedTypeAggs.stream().mapToLong(AggregationItemDto::getCount).sum();
        return new ResourceSearchResultDto(resourceDtos, totalCount, formattedTypeAggs, regionAggs, statusAggs, projectAggs);
    }

    public final String formatTypeLabel(final String type) {
        if (type == null || type.isBlank()) {
            return "Unknown";
        }
        switch (type.toLowerCase()) {
            case "compute":
            case "vm":
                return "VMs";
            case "storage":
                return "Buckets";
            case "vmdisks":
            case "disk":
            case "volume":
                return "VM Disks";
            case "network-vpc":
                return "VPCs";
            case "network":
                return "Load Balancers";
            case "billing":
            case "billing-org":
                return "Invoices";
            case "iam":
                return "IAM Policies";
            case "public-ip":
            case "publicip":
            case "publicips":
                return "Public IPs";
            case "dns-zone":
            case "dns":
            case "dnszone":
            case "dnszones":
                return "DNS Zones";
            case "dns-record-set":
            case "dns-record":
            case "dnsrecord":
            case "dnsrecordset":
            case "dnsrecordsets":
                return "DNS Record Sets";
            case "database":
            case "databases":
            case "db":
            case "dbs":
                return "Databases";
            case "ske":
            case "kubernetes":
            case "k8s":
            case "cluster":
            case "clusters":
                return "Kubernetes Clusters";
            default:
                return Character.toUpperCase(type.charAt(0)) + type.substring(1) + "s";
        }
    }

    public static String formatRegionLabel(final String regionKey) {
        if (regionKey == null || regionKey.isBlank()) {
            return "global";
        }
        final String norm = regionKey.trim().toLowerCase();
        if ("eu01".equals(norm) || "eu-01".equals(norm) || "eu-central-1".equals(norm) || norm.startsWith("eu01-") || norm.contains("germany")) {
            return "eu01 (Germany)";
        }
        if ("eu02".equals(norm) || "eu-02".equals(norm) || norm.startsWith("eu02-") || norm.contains("austria")) {
            return "eu02 (Austria)";
        }
        if ("global".equals(norm)) {
            return "global";
        }
        return regionKey;
    }

    public final List<StackitResourceDto> listAll() {
        return listAll(null);
    }

    public final List<StackitResourceDto> listAll(final String query) {
        return searchResources(query).getResources();
    }

    public final List<BillingSummaryDto> getBillingSummary() {
        // Get current year and month in UTC
        final ZonedDateTime nowUtc = Instant.now().atZone(ZoneOffset.UTC);
        final int currentYear = nowUtc.getYear();
        final int currentMonth = nowUtc.getMonthValue();

        // Fetch all active billing/billing-org resources
        final List<StackitEntity> billingEntities = repository != null
                ? repository.list("type in (?1, ?2) and deletedAt is null",
                        StackitConstants.RESOURCE_TYPE_BILLING,
                        StackitConstants.RESOURCE_TYPE_BILLING_ORG)
                : java.util.Collections.emptyList();

        // Filter for current month in UTC
        final List<StackitEntity> currentMonthEntities = billingEntities.stream()
                .filter(e -> {
                    if (e.getCreatedAt() == null) {
                        return false;
                    }
                    final ZonedDateTime zdt = e.getCreatedAt().atZone(ZoneOffset.UTC);
                    return zdt.getYear() == currentYear && zdt.getMonthValue() == currentMonth;
                })
                .collect(Collectors.toList());

        // Discover projects to map names
        final java.util.Map<String, String> projectNames = projectDiscoveryService != null 
                ? projectDiscoveryService.getProjectNamesMap() 
                : java.util.Collections.emptyMap();

        // Group and aggregate by projectId, type, and currency
        final java.util.Map<String, BillingSummaryDto> aggregated = new java.util.LinkedHashMap<>();

        for (final StackitEntity entity : currentMonthEntities) {
            final String projectId = entity.getProjectId() != null ? entity.getProjectId() : StackitConstants.UNKNOWN_PROJECT_ID;
            final String type = StackitConstants.RESOURCE_TYPE_BILLING_ORG.equalsIgnoreCase(entity.getType()) ? "Organization" : "Project";
            
            Double amount = 0.0;
            String currency = "";
            if (entity.getData() != null) {
                final Object amt = entity.getData().get("amount");
                if (amt instanceof Number) {
                    amount = ((Number) amt).doubleValue();
                }
                final Object curr = entity.getData().get("currency");
                if (curr != null) {
                    currency = curr.toString();
                }
            }

            final String aggKey = projectId + ":" + type + ":" + currency;
            if (aggregated.containsKey(aggKey)) {
                final BillingSummaryDto existing = aggregated.get(aggKey);
                existing.setAmount(existing.getAmount() + amount);
            } else {
                String name = projectId;
                if ("Organization".equals(type)) {
                    name = "Organization";
                } else if (projectNames.containsKey(projectId)) {
                    name = projectNames.get(projectId);
                } else if (entity.getName() != null && !entity.getName().isBlank()) {
                    name = entity.getName();
                }
                
                final BillingSummaryDto summary = new BillingSummaryDto(
                        projectId,
                        name,
                        type,
                        amount,
                        currency
                );
                aggregated.put(aggKey, summary);
            }
        }

        final List<BillingSummaryDto> result = new java.util.ArrayList<>(aggregated.values());
        result.sort((final BillingSummaryDto a, final BillingSummaryDto b) -> {
            final boolean aIsOrg = "Organization".equalsIgnoreCase(a.getType());
            final boolean bIsOrg = "Organization".equalsIgnoreCase(b.getType());
            if (aIsOrg && !bIsOrg) {
                return -1;
            }
            if (!aIsOrg && bIsOrg) {
                return 1;
            }
            final double aAmount = a.getAmount() != null ? a.getAmount() : 0.0;
            final double bAmount = b.getAmount() != null ? b.getAmount() : 0.0;
            final int cmp = Double.compare(bAmount, aAmount); // descending by cost
            if (cmp != 0) {
                return cmp;
            }
            final String aName = a.getName() != null ? a.getName() : "";
            final String bName = b.getName() != null ? b.getName() : "";
            return aName.compareToIgnoreCase(bName);
        });

        return result;
    }

    public final com.landvoigtit.stackit.resourceexplorer.access.AccessIssuesSummaryDto getAccessIssues() {
        if (accessIssueRegistry == null) {
            return com.landvoigtit.stackit.resourceexplorer.access.AccessIssuesSummaryDto.builder()
                    .matrix(java.util.Collections.emptyList())
                    .issues(java.util.Collections.emptyList())
                    .build();
        }
        final com.landvoigtit.stackit.resourceexplorer.access.AccessIssuesSummaryDto summary = accessIssueRegistry.getSummary();
        if (summary.getTotalProjectsChecked() == 0 && projectDiscoveryService != null) {
            final java.util.Map<String, String> projectNames = projectDiscoveryService.getProjectNamesMap();
            if (projectNames != null) {
                for (final java.util.Map.Entry<String, String> entry : projectNames.entrySet()) {
                    accessIssueRegistry.registerProject(entry.getKey(), entry.getValue());
                }
                return accessIssueRegistry.getSummary();
            }
        }
        return summary;
    }
}
