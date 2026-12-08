package com.landvoigtit.stackit.resourceexplorer;

import com.landvoigtit.stackit.resourceexplorer.persistence.StackitEntity;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitResourceRepository;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

public class StackitResourceServiceTest {

    private StackitResourceService service;

    @BeforeEach
    public final void setUp() {
        final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        service = new StackitResourceService(null, validator, null, null);
    }

    @Test
    public final void testMappingDtoToEntity() {
        final StackitResourceDto dto = new StackitResourceDto();
        final String idStr = UUID.randomUUID().toString();
        dto.setId(idStr);
        dto.setResourceId("stackit-vm-123");
        dto.setName("test-resource");
        dto.setType("virtual-machine");
        dto.setStatus("RUNNING");
        dto.setRegion("eu-west-1");
        dto.setProjectId("project-123");
        dto.setTags(Map.of("key1", "val1"));
        dto.setData(Map.of("key2", "val2"));

        final StackitEntity entity = service.mapToEntity(dto);
        assertNotNull(entity);
        assertEquals(UUID.fromString(idStr), entity.getId());
        assertEquals("stackit-vm-123", entity.getResourceId());
        assertEquals("test-resource", entity.getName());
        assertEquals("virtual-machine", entity.getType());
        assertEquals("RUNNING", entity.getStatus());
        assertEquals("eu-west-1", entity.getRegion());
        assertEquals("project-123", entity.getProjectId());
        assertEquals("val1", entity.getTags().get("key1"));
        assertEquals("val2", entity.getData().get("key2"));
    }

    @Test
    public final void testMappingEntityToDto() {
        final StackitEntity entity = new StackitEntity();
        final UUID id = UUID.randomUUID();
        entity.setId(id);
        entity.setResourceId("stackit-vm-123");
        entity.setName("test-resource");
        entity.setType("virtual-machine");
        entity.setStatus("RUNNING");
        entity.setRegion("eu-west-1");
        entity.setProjectId("project-123");
        final Instant now = Instant.now();
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        entity.setTags(Map.of("key1", "val1"));
        entity.setData(Map.of("key2", "val2"));

        final StackitResourceDto dto = service.mapToDto(entity);
        assertNotNull(dto);
        assertEquals(id.toString(), dto.getId());
        assertEquals("stackit-vm-123", dto.getResourceId());
        assertEquals("test-resource", dto.getName());
        assertEquals("virtual-machine", dto.getType());
        assertEquals("RUNNING", dto.getStatus());
        assertEquals("eu-west-1", dto.getRegion());
        assertEquals("project-123", dto.getProjectId());
        assertEquals(now.atOffset(ZoneOffset.UTC), dto.getCreatedAt());
        assertEquals(now.atOffset(ZoneOffset.UTC), dto.getUpdatedAt());
        assertEquals("val1", dto.getTags().get("key1"));
        assertEquals("val2", dto.getData().get("key2"));
    }

    @Test
    public final void testMapToDtoDeletedEntityOverridesStatusAndMetadata() {
        final UUID id = UUID.randomUUID();
        final Instant now = Instant.now();
        final StackitEntity entity = new StackitEntity();
        entity.setId(id);
        entity.setResourceId("mariadb-uqtx53pmtvhq");
        entity.setName("mariadb-uqtx53pmtvhq");
        entity.setType("database");
        entity.setStatus("active");
        entity.setRegion("eu02");
        entity.setProjectId("c2cc46ae-e432-4e4a-b4df-42a4066c344b");
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        entity.setDeletedAt(now);
        entity.setData(Map.of("status", "active", "state", "active", "engine", "mariadb"));

        final StackitResourceDto dto = service.mapToDto(entity);
        assertNotNull(dto);
        assertEquals(com.landvoigtit.stackit.resourceexplorer.config.StackitConstants.STATUS_DELETED, dto.getStatus());
        assertNotNull(dto.getDeletedAt());
        assertEquals("deleted", dto.getData().get("status"));
        assertEquals("deleted", dto.getData().get("state"));
        assertEquals("mariadb", dto.getData().get("engine"));
    }

    @Test
    public final void testValidationSuccess() {
        final StackitResourceDto dto = new StackitResourceDto();
        dto.setId(UUID.randomUUID().toString());
        dto.setResourceId("stackit-vm-123");
        dto.setName("test-resource");
        dto.setType("virtual-machine");
        dto.setStatus("RUNNING");
        dto.setRegion("eu-west-1");
        dto.setProjectId("project-123");

        assertDoesNotThrow(() -> service.validate(dto));
    }

    @Test
    public final void testValidationInvalidUuid() {
        final StackitResourceDto dto = new StackitResourceDto();
        dto.setId("not-a-uuid");
        dto.setResourceId("stackit-vm-123");
        dto.setName("test-resource");
        dto.setType("virtual-machine");
        dto.setStatus("RUNNING");
        dto.setRegion("eu-west-1");
        dto.setProjectId("project-123");

        final Exception exception = assertThrows(IllegalArgumentException.class, () -> service.validate(dto));
        assertTrue(exception.getMessage().contains("UUID"));
    }

    @Test
    public final void testValidationEmptyFields() {
        final StackitResourceDto dto = new StackitResourceDto();
        dto.setId(UUID.randomUUID().toString());
        dto.setResourceId("stackit-vm-123");
        dto.setName("");
        dto.setType("virtual-machine");
        dto.setStatus("RUNNING");
        dto.setRegion("eu-west-1");
        dto.setProjectId("project-123");

        final Exception exception = assertThrows(IllegalArgumentException.class, () -> service.validate(dto));
        assertTrue(exception.getMessage().contains("name"));
    }

    @Test
    public final void testValidationNameTooLong() {
        final StackitResourceDto dto = new StackitResourceDto();
        dto.setId(UUID.randomUUID().toString());
        dto.setResourceId("stackit-vm-123");
        dto.setName("a".repeat(256));
        dto.setType("virtual-machine");
        dto.setStatus("RUNNING");
        dto.setRegion("eu-west-1");
        dto.setProjectId("project-123");

        final Exception exception = assertThrows(IllegalArgumentException.class, () -> service.validate(dto));
        assertTrue(exception.getMessage().contains("name"));
    }

    @Test
    public void testSearchResourcesWithAggregations() {
        final boolean[] searchCalled = new boolean[]{false};
        final StackitEntity sample = new StackitEntity();
        sample.setId(UUID.randomUUID());
        sample.setName("sample-res");
        sample.setResourceId("sample-id");
        sample.setType("compute");
        sample.setStatus("READY");
        sample.setRegion("eu01");
        sample.setProjectId("proj-1");

        final StackitResourceRepository repoFake = new StackitResourceRepository() {
            @Override
            public java.util.List<StackitEntity> search(String query, int limit) {
                searchCalled[0] = true;
                return java.util.List.of(sample);
            }

            @Override
            public java.util.List<AggregationItemDto> aggregateByType(String query) {
                return java.util.List.of(
                        new AggregationItemDto("compute", 120L),
                        new AggregationItemDto("storage", 80L)
                );
            }

            @Override
            public java.util.List<AggregationItemDto> aggregateByRegion(String query) {
                return java.util.List.of(new AggregationItemDto("eu01", 200L));
            }

            @Override
            public java.util.List<AggregationItemDto> aggregateByStatus(String query) {
                return java.util.List.of(new AggregationItemDto("ACTIVE", 195L), new AggregationItemDto("DELETED", 5L));
            }

            @Override
            public java.util.List<AggregationItemDto> aggregateByProject(String query) {
                return java.util.List.of(
                        new AggregationItemDto("11111111-1111-1111-1111-111111111111", 150L),
                        new AggregationItemDto("Global / No Project", 50L)
                );
            }

            @Override
            public AggregationsResult aggregateAll(String query, boolean excludeDeleted) {
                return new AggregationsResult(
                        aggregateByType(query),
                        aggregateByRegion(query),
                        aggregateByStatus(query),
                        aggregateByProject(query)
                );
            }
        };

        final StackitProjectDiscoveryService discoveryFake = new StackitProjectDiscoveryService(null, null) {
            @Override
            public java.util.List<cloud.stackit.sdk.resourcemanager.v0api.model.Project> discoverProjects() {
                final cloud.stackit.sdk.resourcemanager.v0api.model.Project p = new cloud.stackit.sdk.resourcemanager.v0api.model.Project();
                p.setProjectId(UUID.fromString("11111111-1111-1111-1111-111111111111"));
                p.setName("Production Project");
                return java.util.List.of(p);
            }

            @Override
            public java.util.Map<String, String> getProjectNamesMap() {
                return java.util.Map.of("11111111-1111-1111-1111-111111111111", "Production Project");
            }
        };

        final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        final StackitResourceService svc = new StackitResourceService(repoFake, validator, discoveryFake, null);

        final ResourceSearchResultDto result = svc.searchResources("sample");
        assertTrue(searchCalled[0]);
        assertEquals(1, result.getResources().size());
        assertEquals(200L, result.getTotalCount());
        assertEquals(2, result.getTypeAggregations().size());
        assertEquals("VMs", result.getTypeAggregations().get(0).getKey());
        assertEquals(120L, result.getTypeAggregations().get(0).getCount());
        assertEquals("Buckets", result.getTypeAggregations().get(1).getKey());
        assertEquals(80L, result.getTypeAggregations().get(1).getCount());

        assertEquals(1, result.getRegionAggregations().size());
        assertEquals("eu01 (Germany)", result.getRegionAggregations().get(0).getKey());
        assertEquals("eu01", result.getRegionAggregations().get(0).getRawKey());
        assertEquals(200L, result.getRegionAggregations().get(0).getCount());

        assertEquals(2, result.getStatusAggregations().size());
        assertEquals("ACTIVE", result.getStatusAggregations().get(0).getKey());
        assertEquals(195L, result.getStatusAggregations().get(0).getCount());
        assertEquals("DELETED", result.getStatusAggregations().get(1).getKey());
        assertEquals(5L, result.getStatusAggregations().get(1).getCount());

        assertNotNull(result.getProjectAggregations());
        assertEquals(2, result.getProjectAggregations().size());
        assertEquals("Production Project", result.getProjectAggregations().get(0).getKey());
        assertEquals(150L, result.getProjectAggregations().get(0).getCount());
        assertEquals("Global / No Project", result.getProjectAggregations().get(1).getKey());
        assertEquals(50L, result.getProjectAggregations().get(1).getCount());
    }

    @Test
    public void testListAllWithSearchQuery() {
        final StackitEntity sample = new StackitEntity();
        sample.setId(UUID.randomUUID());
        sample.setName("sample-res");
        sample.setResourceId("sample-id");
        sample.setType("vm");
        sample.setStatus("READY");
        sample.setRegion("eu01");
        sample.setProjectId("proj-1");

        final StackitResourceRepository repoFake = new StackitResourceRepository() {
            @Override
            public java.util.List<StackitEntity> search(String query, int limit) {
                return java.util.List.of(sample);
            }

            @Override
            public java.util.List<AggregationItemDto> aggregateByType(String query) {
                return java.util.List.of(new AggregationItemDto("vm", 1L));
            }

            @Override
            public java.util.List<AggregationItemDto> aggregateByRegion(String query) {
                return java.util.List.of(new AggregationItemDto("eu01", 1L));
            }

            @Override
            public java.util.List<AggregationItemDto> aggregateByStatus(String query) {
                return java.util.List.of(new AggregationItemDto("READY", 1L));
            }

            @Override
            public java.util.List<AggregationItemDto> aggregateByProject(String query) {
                return java.util.List.of(new AggregationItemDto("proj-1", 1L));
            }

            @Override
            public AggregationsResult aggregateAll(String query, boolean excludeDeleted) {
                return new AggregationsResult(
                        aggregateByType(query),
                        aggregateByRegion(query),
                        aggregateByStatus(query),
                        aggregateByProject(query)
                );
            }
        };

        final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        final StackitResourceService svc = new StackitResourceService(repoFake, validator, null, null);

        final java.util.List<StackitResourceDto> searchResults = svc.listAll("some-query");
        assertEquals(1, searchResults.size());
        assertEquals("sample-res", searchResults.get(0).getName());

        final java.util.List<StackitResourceDto> allResults = svc.listAll(null);
        assertEquals(1, allResults.size());
    }

    @Test
    public void testFormatTypeLabel() {
        assertEquals("VMs", service.formatTypeLabel("compute"));
        assertEquals("VMs", service.formatTypeLabel("vm"));
        assertEquals("Buckets", service.formatTypeLabel("storage"));
        assertEquals("VM Disks", service.formatTypeLabel("vmdisks"));
        assertEquals("VM Disks", service.formatTypeLabel("disk"));
        assertEquals("VM Disks", service.formatTypeLabel("volume"));
        assertEquals("VPCs", service.formatTypeLabel("network-vpc"));
        assertEquals("Load Balancers", service.formatTypeLabel("network"));
        assertEquals("Invoices", service.formatTypeLabel("billing"));
        assertEquals("Invoices", service.formatTypeLabel("billing-org"));
        assertEquals("IAM Policies", service.formatTypeLabel("iam"));
        assertEquals("DNS Zones", service.formatTypeLabel("dns-zone"));
        assertEquals("DNS Zones", service.formatTypeLabel("dns"));
        assertEquals("DNS Zones", service.formatTypeLabel("dnszone"));
        assertEquals("DNS Zones", service.formatTypeLabel("dnszones"));
        assertEquals("DNS Record Sets", service.formatTypeLabel("dns-record-set"));
        assertEquals("DNS Record Sets", service.formatTypeLabel("dns-record"));
        assertEquals("DNS Record Sets", service.formatTypeLabel("dnsrecordset"));
        assertEquals("Unknown", service.formatTypeLabel(null));
        assertEquals("Unknown", service.formatTypeLabel("  "));
        assertEquals("Databases", service.formatTypeLabel("database"));
        assertEquals("Databases", service.formatTypeLabel("databases"));
        assertEquals("Databases", service.formatTypeLabel("db"));
        assertEquals("Databases", service.formatTypeLabel("dbs"));
        assertEquals("Kubernetes Clusters", service.formatTypeLabel("ske"));
        assertEquals("Kubernetes Clusters", service.formatTypeLabel("kubernetes"));
        assertEquals("Kubernetes Clusters", service.formatTypeLabel("k8s"));
        assertEquals("Kubernetes Clusters", service.formatTypeLabel("cluster"));
        assertEquals("Kubernetes Clusters", service.formatTypeLabel("clusters"));
    }

    @Test
    public void testBillingSummaryUsesProjectNamesMap() {
        final StackitEntity billingItem = new StackitEntity();
        billingItem.setId(UUID.randomUUID());
        billingItem.setType("billing");
        billingItem.setProjectId("proj-123");
        billingItem.setCreatedAt(Instant.now());
        billingItem.setData(Map.of("amount", 42.50, "currency", "EUR"));

        final StackitResourceRepository repoFake = new StackitResourceRepository() {
            @Override
            public java.util.List<StackitEntity> list(String query, Object... params) {
                return java.util.List.of(billingItem);
            }
        };

        final StackitProjectDiscoveryService discoveryMock = org.mockito.Mockito.mock(StackitProjectDiscoveryService.class);
        org.mockito.Mockito.when(discoveryMock.getProjectNamesMap()).thenReturn(Map.of("proj-123", "Cool Project"));

        final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        final StackitResourceService svc = new StackitResourceService(repoFake, validator, discoveryMock, null, null);

        final java.util.List<BillingSummaryDto> summaries = svc.getBillingSummary();
        assertNotNull(summaries);
        assertEquals(1, summaries.size());
        assertEquals("Cool Project", summaries.get(0).getName());
        assertEquals("proj-123", summaries.get(0).getId());
        assertEquals(42.50, summaries.get(0).getAmount());
        assertEquals("EUR", summaries.get(0).getCurrency());

        org.mockito.Mockito.verify(discoveryMock, org.mockito.Mockito.times(1)).getProjectNamesMap();
        org.mockito.Mockito.verify(discoveryMock, org.mockito.Mockito.never()).discoverProjects();
    }

    @Test
    public void testGetBillingSummaryWhenEmptyDoesNotInvokeScraper() {
        final StackitResourceRepository repoFake = new StackitResourceRepository() {
            @Override
            public java.util.List<StackitEntity> list(String query, Object... params) {
                return java.util.Collections.emptyList();
            }
        };

        final StackitProjectDiscoveryService discoveryMock = org.mockito.Mockito.mock(StackitProjectDiscoveryService.class);
        final com.landvoigtit.stackit.resourceexplorer.billing.BillingResourceScraper scraperMock =
                org.mockito.Mockito.mock(com.landvoigtit.stackit.resourceexplorer.billing.BillingResourceScraper.class);

        final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        final StackitResourceService svc = new StackitResourceService(repoFake, validator, discoveryMock, scraperMock, null);

        final java.util.List<BillingSummaryDto> summaries = svc.getBillingSummary();
        assertNotNull(summaries);
        assertTrue(summaries.isEmpty(), "Should return empty list when no billing entities exist");

        // Crucial security check: Billing scraper should NEVER be synchronously invoked on GET request
        org.mockito.Mockito.verify(scraperMock, org.mockito.Mockito.never()).scrape();
    }

    @Test
    public void testGetAccessIssuesUsesProjectNamesMap() {
        final com.landvoigtit.stackit.resourceexplorer.access.AccessIssueRegistry registry = new com.landvoigtit.stackit.resourceexplorer.access.AccessIssueRegistry();
        final StackitProjectDiscoveryService discoveryMock = org.mockito.Mockito.mock(StackitProjectDiscoveryService.class);
        org.mockito.Mockito.when(discoveryMock.getProjectNamesMap()).thenReturn(Map.of("proj-123", "Cool Project"));

        final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        final StackitResourceService svc = new StackitResourceService(null, validator, discoveryMock, null, registry);

        final com.landvoigtit.stackit.resourceexplorer.access.AccessIssuesSummaryDto summary = svc.getAccessIssues();
        assertNotNull(summary);
        assertEquals(1, summary.getTotalProjectsChecked());
        assertEquals("Cool Project", summary.getMatrix().get(0).getProjectName());

        org.mockito.Mockito.verify(discoveryMock, org.mockito.Mockito.times(1)).getProjectNamesMap();
        org.mockito.Mockito.verify(discoveryMock, org.mockito.Mockito.never()).discoverProjects();
    }
}
