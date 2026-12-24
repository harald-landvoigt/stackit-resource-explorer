package com.landvoigtit.stackit.resourceexplorer.ske;

import cloud.stackit.sdk.resourcemanager.v0api.model.Project;
import com.landvoigtit.stackit.resourceexplorer.StackitProjectDiscoveryService;
import com.landvoigtit.stackit.resourceexplorer.access.AccessIssueRegistry;
import com.landvoigtit.stackit.resourceexplorer.config.StackitConstants;
import com.landvoigtit.stackit.resourceexplorer.config.StackitSdkConfig;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitEntity;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitResourceRepository;
import jakarta.validation.Validation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class SkeResourceScraperTest {

    private SkeApiClient apiClientMock;
    private StackitProjectDiscoveryService discoveryMock;
    private StackitResourceRepository repoMock;
    private AccessIssueRegistry registryMock;
    private StackitSdkConfig sdkConfigMock;
    private SkeResourceScraper scraper;

    @BeforeEach
    public void setUp() {
        apiClientMock = mock(SkeApiClient.class);
        discoveryMock = mock(StackitProjectDiscoveryService.class);
        repoMock = mock(StackitResourceRepository.class);
        registryMock = mock(AccessIssueRegistry.class);
        sdkConfigMock = mock(StackitSdkConfig.class);

        when(sdkConfigMock.getRegions()).thenReturn(List.of("eu01", "eu02"));

        scraper = new SkeResourceScraper();
        scraper.skeApiClient = apiClientMock;
        scraper.projectDiscoveryService = discoveryMock;
        scraper.repository = repoMock;
        scraper.accessIssueRegistry = registryMock;
        scraper.sdkConfig = sdkConfigMock;
        scraper.validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    private static Project project(final String uuid, final String name) {
        final Project p = new Project();
        p.setProjectId(UUID.fromString(uuid));
        p.setName(name);
        return p;
    }

    @Test
    public void testScrapeAllRegionsIncludingCustomRegionAndSameNameIsolation() throws IOException {
        when(sdkConfigMock.getRegions()).thenReturn(List.of("eu01", "eu02", "eu03"));
        final String projId = "11111111-1111-1111-1111-111111111111";
        when(discoveryMock.discoverProjects()).thenReturn(List.of(project(projId, "Multi-Region Project")));

        final Map<String, Object> sharedCluster = Map.of(
                "name", "app-cluster",
                "status", Map.of("aggregated", "STATE_HEALTHY"),
                "kubernetes", Map.of("version", "1.30.2")
        );
        when(apiClientMock.listClusters(projId, "eu01")).thenReturn(List.of(sharedCluster));
        when(apiClientMock.listClusters(projId, "eu02")).thenReturn(List.of(sharedCluster));
        when(apiClientMock.listClusters(projId, "eu03")).thenReturn(List.of(Map.of(
                "name", "eu03-cluster",
                "status", Map.of("aggregated", "STATE_HIBERNATED")
        )));

        scraper.scrape();

        final ArgumentCaptor<StackitEntity> entityCaptor = ArgumentCaptor.forClass(StackitEntity.class);
        verify(repoMock, times(3)).persistOrUpdate(entityCaptor.capture());

        final List<StackitEntity> saved = entityCaptor.getAllValues();
        assertEquals(3, saved.size());
        assertTrue(saved.stream().anyMatch(e -> "eu01/app-cluster".equals(e.getResourceId()) && "eu01".equals(e.getRegion())));
        assertTrue(saved.stream().anyMatch(e -> "eu02/app-cluster".equals(e.getResourceId()) && "eu02".equals(e.getRegion())));
        assertTrue(saved.stream().anyMatch(e -> "eu03/eu03-cluster".equals(e.getResourceId()) && "eu03".equals(e.getRegion())));

        verify(repoMock, times(1)).softDeleteMissing(
                eq(StackitConstants.RESOURCE_TYPE_SKE),
                eq(projId),
                argThat(ids -> ids.containsAll(List.of("eu01/app-cluster", "eu02/app-cluster", "eu03/eu03-cluster")))
        );
        verify(registryMock, times(1)).recordSuccess(projId, "Multi-Region Project", StackitConstants.RESOURCE_TYPE_SKE, "eu01");
        verify(registryMock, times(1)).recordSuccess(projId, "Multi-Region Project", StackitConstants.RESOURCE_TYPE_SKE, "eu02");
        verify(registryMock, times(1)).recordSuccess(projId, "Multi-Region Project", StackitConstants.RESOURCE_TYPE_SKE, "eu03");
    }

    @Test
    public void testScrapeMultipleProjectsIsolatesFailures() throws IOException {
        final String projA = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
        final String projB = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
        when(discoveryMock.discoverProjects()).thenReturn(List.of(
                project(projA, "Project A"),
                project(projB, "Project B")
        ));

        when(apiClientMock.listClusters(eq(projA), anyString()))
                .thenThrow(new IOException("HTTP 403 Forbidden - missing ske.cluster.list"));
        when(apiClientMock.listClusters(projB, "eu01")).thenReturn(List.of(
                Map.of("name", "cluster-b", "status", Map.of("aggregated", "STATE_HEALTHY"))
        ));
        when(apiClientMock.listClusters(projB, "eu02")).thenReturn(List.of());

        scraper.scrape();

        verify(registryMock, times(1)).recordFailure(
                eq(projA), eq("Project A"), eq(StackitConstants.RESOURCE_TYPE_SKE), eq("eu01"), eq(403), contains("403"));
        verify(registryMock, times(1)).recordFailure(
                eq(projA), eq("Project A"), eq(StackitConstants.RESOURCE_TYPE_SKE), eq("eu02"), eq(403), contains("403"));
        verify(repoMock, never()).softDeleteMissing(StackitConstants.RESOURCE_TYPE_SKE, projA, List.of());

        verify(repoMock, times(1)).persistOrUpdate(argThat(e -> "eu01/cluster-b".equals(e.getResourceId())));
        verify(repoMock, times(1)).softDeleteMissing(
                eq(StackitConstants.RESOURCE_TYPE_SKE), eq(projB), eq(List.of("eu01/cluster-b")));
        verify(registryMock, times(1)).recordSuccess(projB, "Project B", StackitConstants.RESOURCE_TYPE_SKE, "eu01");
        verify(registryMock, times(1)).recordSuccess(projB, "Project B", StackitConstants.RESOURCE_TYPE_SKE, "eu02");
    }

    @Test
    public void testMixedRegionalOutcomesDisabledServiceAllowsSoftDelete() throws IOException {
        final String projId = "22222222-2222-2222-2222-222222222222";
        when(discoveryMock.discoverProjects()).thenReturn(List.of(project(projId, "Mixed Disabled Project")));

        when(apiClientMock.listClusters(projId, "eu01")).thenReturn(List.of(
                Map.of("name", "live-eu01", "status", Map.of("aggregated", "STATE_HEALTHY"))
        ));
        when(apiClientMock.listClusters(projId, "eu02"))
                .thenThrow(new IOException("HTTP 403: Service not enabled for region eu02"));

        scraper.scrape();

        verify(repoMock, times(1)).persistOrUpdate(argThat(e -> "eu01/live-eu01".equals(e.getResourceId())));
        verify(repoMock, times(1)).softDeleteMissing(
                StackitConstants.RESOURCE_TYPE_SKE, projId, List.of("eu01/live-eu01"));
        // eu02 is disabled but eu01 is accessible: the project cell must distinguish project/region,
        // so success is recorded for eu01 and SERVICE_NOT_ENABLED only for eu02
        verify(registryMock, times(1)).recordServiceNotEnabled(projId, "Mixed Disabled Project", StackitConstants.RESOURCE_TYPE_SKE, "eu02");
        verify(registryMock, times(1)).recordSuccess(projId, "Mixed Disabled Project", StackitConstants.RESOURCE_TYPE_SKE, "eu01");
        verify(registryMock, never()).recordFailure(any(), any(), any(), any(), any(), any());
    }

    @Test
    public void testMixedRegionalOutcomesTransientErrorOr403SkipsSoftDelete() throws IOException {
        final String proj403 = "33333333-3333-3333-3333-333333333333";
        final String proj500 = "44444444-4444-4444-4444-444444444444";
        when(discoveryMock.discoverProjects()).thenReturn(List.of(
                project(proj403, "Mixed 403 Project"),
                project(proj500, "Mixed 500 Project")
        ));

        when(apiClientMock.listClusters(proj403, "eu01")).thenReturn(List.of(Map.of("name", "c-403-ok")));
        when(apiClientMock.listClusters(proj403, "eu02")).thenThrow(new IOException("HTTP 403 Forbidden"));

        when(apiClientMock.listClusters(proj500, "eu01")).thenReturn(List.of(Map.of("name", "c-500-ok")));
        when(apiClientMock.listClusters(proj500, "eu02")).thenThrow(new IOException("HTTP 500 Internal Server Error"));

        scraper.scrape();

        verify(repoMock, times(1)).persistOrUpdate(argThat(e -> "eu01/c-403-ok".equals(e.getResourceId())));
        verify(repoMock, times(1)).persistOrUpdate(argThat(e -> "eu01/c-500-ok".equals(e.getResourceId())));
        verify(repoMock, never()).softDeleteMissing(eq(StackitConstants.RESOURCE_TYPE_SKE), eq(proj403), anyList());
        verify(repoMock, never()).softDeleteMissing(eq(StackitConstants.RESOURCE_TYPE_SKE), eq(proj500), anyList());
        verify(registryMock, times(1)).recordFailure(
                eq(proj403), eq("Mixed 403 Project"), eq(StackitConstants.RESOURCE_TYPE_SKE), eq("eu02"), eq(403), contains("403"));
    }

    @Test
    public void testTruncatedListingSkipsSoftDeleteMissing() throws IOException {
        final String projId = "55555555-5555-5555-5555-555555555555";
        when(discoveryMock.discoverProjects()).thenReturn(List.of(project(projId, "Truncated Project")));

        when(apiClientMock.listClusters(projId, "eu01"))
                .thenThrow(new SkeApiClient.TruncatedListingException("Repeated cursor detected"));
        when(apiClientMock.listClusters(projId, "eu02")).thenReturn(List.of());

        scraper.scrape();

        verify(repoMock, never()).softDeleteMissing(anyString(), anyString(), anyList());
        // eu01 listing was truncated (no status), eu02 succeeded
        verify(registryMock, times(1)).recordSuccess(projId, "Truncated Project", StackitConstants.RESOURCE_TYPE_SKE, "eu02");
        verify(registryMock, never()).recordServiceNotEnabled(anyString(), anyString(), anyString(), any());
        verify(registryMock, never()).recordFailure(any(), any(), any(), any(), any(), any());
    }

    @Test
    public void testVpcCrossReferencingSetsMatchedVpcName() throws IOException {
        when(sdkConfigMock.getRegions()).thenReturn(List.of("eu01"));
        final String projId = "66666666-6666-6666-6666-666666666666";
        when(discoveryMock.discoverProjects()).thenReturn(List.of(project(projId, "VPC Link Project")));

        final StackitEntity vpc = new StackitEntity();
        vpc.setId(UUID.fromString("99999999-9999-9999-9999-999999999999"));
        vpc.setResourceId("vpc-net-01");
        vpc.setName("corporate-prod-vpc");
        when(repoMock.list(anyString(), eq(StackitConstants.RESOURCE_TYPE_NETWORK_VPC), eq(projId)))
                .thenReturn(List.of(vpc));

        when(apiClientMock.listClusters(projId, "eu01")).thenReturn(List.of(Map.of(
                "name", "linked-k8s",
                "network", Map.of("id", "vpc-net-01", "controlPlane", Map.of("accessScope", "SNA")),
                "status", Map.of("aggregated", "STATE_HEALTHY")
        )));

        scraper.scrape();

        verify(repoMock, times(1)).persistOrUpdate(argThat(e ->
                "eu01/linked-k8s".equals(e.getResourceId())
                        && "corporate-prod-vpc".equals(e.getData().get("matchedVpcName"))));
    }

    @Test
    public void testEmptyProjectsAndNullProjectIdHandledGracefully() {
        when(discoveryMock.discoverProjects()).thenReturn(List.of());
        scraper.scrape();
        verifyNoInteractions(apiClientMock);

        final Project invalidProj = new Project();
        invalidProj.setName("Missing ID");
        when(discoveryMock.discoverProjects()).thenReturn(List.of(invalidProj));
        scraper.scrape();
        verifyNoInteractions(apiClientMock);
    }

    @Test
    public void testOverlappingScrapeIsSkipped() {
        when(discoveryMock.discoverProjects()).thenAnswer(invocation -> {
            // Re-entrant scrape attempt while first run is in progress must be skipped
            scraper.scrape();
            return List.of();
        });

        scraper.scrape();

        verify(discoveryMock, times(1)).discoverProjects();
    }
}
