package com.landvoigtit.stackit.resourceexplorer.compute;

import cloud.stackit.sdk.core.exception.ApiException;
import cloud.stackit.sdk.iaas.v2api.api.IaasApi;
import cloud.stackit.sdk.iaas.v2api.model.Server;
import cloud.stackit.sdk.iaas.v2api.model.ServerListResponse;
import cloud.stackit.sdk.resourcemanager.v0api.model.Project;
import com.landvoigtit.stackit.resourceexplorer.StackitProjectDiscoveryService;
import com.landvoigtit.stackit.resourceexplorer.access.AccessIssueRegistry;
import com.landvoigtit.stackit.resourceexplorer.config.StackitConstants;
import com.landvoigtit.stackit.resourceexplorer.config.StackitSdkConfig;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitEntity;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitResourceRepository;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class ComputeResourceScraperUnitTest {

    private IaasApi iaasApi;
    private StackitProjectDiscoveryService projectDiscoveryService;
    private StackitResourceRepository repository;
    private Validator validator;
    private StackitSdkConfig sdkConfig;
    private AccessIssueRegistry accessIssueRegistry;
    private ComputeResourceScraper scraper;

    private static final UUID PROJECT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String PROJECT_NAME = "Test Project";

    @BeforeEach
    public void setUp() throws Exception {
        iaasApi = mock(IaasApi.class);
        projectDiscoveryService = mock(StackitProjectDiscoveryService.class);
        repository = mock(StackitResourceRepository.class);
        validator = Validation.buildDefaultValidatorFactory().getValidator();
        sdkConfig = mock(StackitSdkConfig.class);
        accessIssueRegistry = mock(AccessIssueRegistry.class);

        when(sdkConfig.getRegions()).thenReturn(List.of("eu01"));

        final Project project = new Project();
        project.setProjectId(PROJECT_ID);
        project.setName(PROJECT_NAME);
        when(projectDiscoveryService.discoverProjects()).thenReturn(List.of(project));

        scraper = new ComputeResourceScraper();
        setField(scraper, "iaasApi", iaasApi);
        setField(scraper, "projectDiscoveryService", projectDiscoveryService);
        setField(scraper, "repository", repository);
        setField(scraper, "validator", validator);
        setField(scraper, "sdkConfig", sdkConfig);
        setField(scraper, "accessIssueRegistry", accessIssueRegistry);
    }

    private void setField(final Object target, final String fieldName, final Object value) throws Exception {
        final Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }

    @Test
    public void testDisabledServiceRegistersServiceNotEnabled() throws Exception {
        final ApiException disabledException = new ApiException(403, "403 Forbidden: {\"message\":\"Service not enabled\"}");
        when(iaasApi.listServers(eq(PROJECT_ID), eq("eu01"), eq(true), isNull()))
                .thenThrow(disabledException);

        scraper.scrape();

        verify(accessIssueRegistry, never()).recordFailure(any(), any(), any(), any(), anyInt(), any());
        verify(accessIssueRegistry, never()).recordSuccess(any(), any(), any(), any());
        verify(accessIssueRegistry, times(1)).recordServiceNotEnabled(eq(PROJECT_ID.toString()), eq(PROJECT_NAME), eq(StackitConstants.RESOURCE_TYPE_COMPUTE), eq("eu01"));
    }

    @Test
    public void testSdk404NotFoundIsNotServiceNotEnabled() throws Exception {
        final ApiException notFoundException = new ApiException(404, "404 Not Found");
        when(iaasApi.listServers(eq(PROJECT_ID), eq("eu01"), eq(true), isNull()))
                .thenThrow(notFoundException);

        scraper.scrape();

        verify(accessIssueRegistry, never()).recordServiceNotEnabled(any(), any(), any(), any());
        verify(accessIssueRegistry, never()).recordFailure(any(), any(), any(), any(), anyInt(), any());
        verify(accessIssueRegistry, never()).recordSuccess(any(), any(), any(), any());
        verify(repository, never()).softDeleteMissing(anyString(), anyString(), anyList());
    }

    @Test
    public void testTruePermissionDeniedRegistersFailure() throws Exception {
        final ApiException forbiddenException = new ApiException(403, "403 Forbidden: User lacks compute.admin permission");
        when(iaasApi.listServers(eq(PROJECT_ID), eq("eu01"), eq(true), isNull()))
                .thenThrow(forbiddenException);

        scraper.scrape();

        verify(accessIssueRegistry, times(1)).recordFailure(
                eq(PROJECT_ID.toString()),
                eq(PROJECT_NAME),
                eq(StackitConstants.RESOURCE_TYPE_COMPUTE),
                eq("eu01"),
                eq(403),
                contains("User lacks compute.admin permission")
        );
        verify(accessIssueRegistry, never()).recordSuccess(any(), any(), any(), any());
        verify(repository, never()).softDeleteMissing(anyString(), anyString(), anyList());
    }

    @Test
    public void testSuccessfulScrapeRegistersSuccess() throws Exception {
        final Server server = new Server(null, null, UUID.randomUUID(), null, null, null, null, "ACTIVE", null);
        server.setName("test-server");
        final ServerListResponse response = new ServerListResponse();
        response.setItems(List.of(server));

        when(iaasApi.listServers(eq(PROJECT_ID), eq("eu01"), eq(true), isNull()))
                .thenReturn(response);

        scraper.scrape();

        verify(accessIssueRegistry, never()).recordFailure(any(), any(), any(), any(), anyInt(), any());
        verify(accessIssueRegistry, times(1)).recordSuccess(eq(PROJECT_ID.toString()), eq(PROJECT_NAME), eq(StackitConstants.RESOURCE_TYPE_COMPUTE), eq("eu01"));
        verify(repository, atLeastOnce()).persistOrUpdate(any());
    }

    @Test
    public void testMultiRegionScrapeCallsSoftDeleteMissing() throws Exception {
        when(sdkConfig.getRegions()).thenReturn(List.of("eu01", "eu02"));

        final UUID eu01Id = UUID.randomUUID();
        final Server eu01Server = new Server(null, null, eu01Id, null, null, null, null, "ACTIVE", null);
        eu01Server.setName("vm-eu01");
        final ServerListResponse eu01Response = new ServerListResponse();
        eu01Response.setItems(List.of(eu01Server));

        final UUID eu02Id = UUID.randomUUID();
        final Server eu02Server = new Server(null, null, eu02Id, null, null, null, null, "ACTIVE", null);
        eu02Server.setName("vm-eu02");
        final ServerListResponse eu02Response = new ServerListResponse();
        eu02Response.setItems(List.of(eu02Server));

        when(iaasApi.listServers(eq(PROJECT_ID), eq("eu01"), eq(true), isNull())).thenReturn(eu01Response);
        when(iaasApi.listServers(eq(PROJECT_ID), eq("eu02"), eq(true), isNull())).thenReturn(eu02Response);

        scraper.scrape();

        final ArgumentCaptor<StackitEntity> entityCaptor = ArgumentCaptor.forClass(StackitEntity.class);
        verify(repository, times(2)).persistOrUpdate(entityCaptor.capture());
        final List<String> regions = entityCaptor.getAllValues().stream().map(StackitEntity::getRegion).toList();
        assertEquals(List.of("eu01", "eu02"), regions);

        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<String>> idsCaptor = ArgumentCaptor.forClass(List.class);
        verify(repository, times(1)).softDeleteMissing(eq(StackitConstants.RESOURCE_TYPE_COMPUTE), eq(PROJECT_ID.toString()), idsCaptor.capture());
        assertTrue(idsCaptor.getValue().containsAll(List.of(eu01Id.toString(), eu02Id.toString())));
        verify(accessIssueRegistry, times(1)).recordSuccess(PROJECT_ID.toString(), PROJECT_NAME, StackitConstants.RESOURCE_TYPE_COMPUTE, "eu01");
        verify(accessIssueRegistry, times(1)).recordSuccess(PROJECT_ID.toString(), PROJECT_NAME, StackitConstants.RESOURCE_TYPE_COMPUTE, "eu02");
    }

    @Test
    public void testPartialRegionFailureSkipsSoftDeleteMissing() throws Exception {
        when(sdkConfig.getRegions()).thenReturn(List.of("eu01", "eu02"));

        final Server eu01Server = new Server(null, null, UUID.randomUUID(), null, null, null, null, "ACTIVE", null);
        eu01Server.setName("vm-eu01");
        final ServerListResponse eu01Response = new ServerListResponse();
        eu01Response.setItems(List.of(eu01Server));

        when(iaasApi.listServers(eq(PROJECT_ID), eq("eu01"), eq(true), isNull())).thenReturn(eu01Response);
        when(iaasApi.listServers(eq(PROJECT_ID), eq("eu02"), eq(true), isNull()))
                .thenThrow(new ApiException(500, "Internal Server Error"));

        scraper.scrape();

        verify(repository, times(1)).persistOrUpdate(any());
        verify(repository, never()).softDeleteMissing(anyString(), anyString(), anyList());
        verify(accessIssueRegistry, times(1)).recordSuccess(PROJECT_ID.toString(), PROJECT_NAME, StackitConstants.RESOURCE_TYPE_COMPUTE, "eu01");
        verify(accessIssueRegistry, never()).recordSuccess(PROJECT_ID.toString(), PROJECT_NAME, StackitConstants.RESOURCE_TYPE_COMPUTE, "eu02");
    }

    @Test
    public void testStructured404ProjectNotFoundInEu02RegistersServiceNotEnabledAndAllowsSoftDelete() throws Exception {
        final AccessIssueRegistry registry = new AccessIssueRegistry();
        setField(scraper, "accessIssueRegistry", registry);
        when(sdkConfig.getRegions()).thenReturn(List.of("eu01", "eu02"));

        final UUID eu01Id = UUID.randomUUID();
        final Server eu01Server = new Server(null, null, eu01Id, null, null, null, null, "ACTIVE", null);
        eu01Server.setName("vm-eu01");
        final ServerListResponse eu01Response = new ServerListResponse();
        eu01Response.setItems(List.of(eu01Server));

        final ApiException iaasProjectNotFound = new ApiException(
                "Not Found", 404, java.util.Map.of(), "{\"code\":404,\"msg\":\"resource not found: project\"}");
        when(iaasApi.listServers(eq(PROJECT_ID), eq("eu01"), eq(true), isNull())).thenReturn(eu01Response);
        when(iaasApi.listServers(eq(PROJECT_ID), eq("eu02"), eq(true), isNull())).thenThrow(iaasProjectNotFound);

        scraper.scrape();

        final var summary = registry.getSummary();
        assertEquals(0, summary.getTotalIssues());
        final var row = summary.getMatrix().getFirst();
        assertEquals(com.landvoigtit.stackit.resourceexplorer.access.AccessStatus.ACCESSIBLE,
                row.getStatuses().get(StackitConstants.RESOURCE_TYPE_COMPUTE));
        assertEquals(com.landvoigtit.stackit.resourceexplorer.access.AccessStatus.ACCESSIBLE,
                row.getRegionStatuses().get(StackitConstants.RESOURCE_TYPE_COMPUTE).get("eu01"));
        assertEquals(com.landvoigtit.stackit.resourceexplorer.access.AccessStatus.SERVICE_NOT_ENABLED,
                row.getRegionStatuses().get(StackitConstants.RESOURCE_TYPE_COMPUTE).get("eu02"));
        verify(repository, times(1)).softDeleteMissing(eq(StackitConstants.RESOURCE_TYPE_COMPUTE), eq(PROJECT_ID.toString()), eq(List.of(eu01Id.toString())));
    }

    @Test
    public void testGeneric404BodyIsNotServiceNotEnabled() throws Exception {
        final ApiException genericNotFound = new ApiException(
                "Not Found", 404, java.util.Map.of(), "{\"msg\":\"not found\"}");
        when(iaasApi.listServers(eq(PROJECT_ID), eq("eu01"), eq(true), isNull()))
                .thenThrow(genericNotFound);

        scraper.scrape();

        verify(accessIssueRegistry, never()).recordServiceNotEnabled(any(), any(), any(), any());
        verify(accessIssueRegistry, never()).recordFailure(any(), any(), any(), any(), anyInt(), any());
        verify(accessIssueRegistry, never()).recordSuccess(any(), any(), any(), any());
        verify(repository, never()).softDeleteMissing(anyString(), anyString(), anyList());
    }

    @Test
    public void testConcurrentScrapeSkipped() throws Exception {
        final Field isScrapingField = ComputeResourceScraper.class.getDeclaredField("isScraping");
        isScrapingField.setAccessible(true);
        final java.util.concurrent.atomic.AtomicBoolean isScraping = (java.util.concurrent.atomic.AtomicBoolean) isScrapingField.get(scraper);
        isScraping.set(true);

        scraper.scrape();

        verify(projectDiscoveryService, never()).discoverProjects();
    }
}
