package com.landvoigtit.stackit.resourceexplorer.network;

import cloud.stackit.sdk.core.exception.ApiException;
import cloud.stackit.sdk.iaas.v2api.api.IaasApi;
import cloud.stackit.sdk.iaas.v2api.model.PublicIp;
import cloud.stackit.sdk.iaas.v2api.model.PublicIpListResponse;
import cloud.stackit.sdk.resourcemanager.v0api.model.Project;
import com.landvoigtit.stackit.resourceexplorer.StackitProjectDiscoveryService;
import com.landvoigtit.stackit.resourceexplorer.access.AccessIssueRegistry;
import com.landvoigtit.stackit.resourceexplorer.config.StackitConstants;
import com.landvoigtit.stackit.resourceexplorer.config.StackitSdkConfig;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitResourceRepository;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class PublicIpResourceScraperUnitTest {

    private IaasApi iaasApi;
    private StackitProjectDiscoveryService projectDiscoveryService;
    private StackitResourceRepository repository;
    private Validator validator;
    private StackitSdkConfig sdkConfig;
    private AccessIssueRegistry accessIssueRegistry;
    private PublicIpResourceScraper scraper;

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

        scraper = new PublicIpResourceScraper();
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
        when(iaasApi.listPublicIPs(eq(PROJECT_ID), eq("eu01"), any()))
                .thenThrow(disabledException);

        scraper.scrape();

        verify(accessIssueRegistry, never()).recordFailure(any(), any(), any(), any(), anyInt(), any());
        verify(accessIssueRegistry, never()).recordSuccess(any(), any(), any(), any());
        verify(accessIssueRegistry, times(1)).recordServiceNotEnabled(eq(PROJECT_ID.toString()), eq(PROJECT_NAME), eq(StackitConstants.RESOURCE_TYPE_PUBLIC_IP), eq("eu01"));
    }

    @Test
    public void testSdk404NotFoundIsNotServiceNotEnabled() throws Exception {
        final ApiException notFoundException = new ApiException(404, "404 Not Found");
        when(iaasApi.listPublicIPs(eq(PROJECT_ID), eq("eu01"), any()))
                .thenThrow(notFoundException);

        scraper.scrape();

        verify(accessIssueRegistry, never()).recordServiceNotEnabled(any(), any(), any(), any());
        verify(accessIssueRegistry, never()).recordFailure(any(), any(), any(), any(), anyInt(), any());
        verify(accessIssueRegistry, never()).recordSuccess(any(), any(), any(), any());
    }

    @Test
    public void testTruePermissionDeniedRegistersFailure() throws Exception {
        final ApiException forbiddenException = new ApiException(403, "403 Forbidden: User lacks publicip.admin permission");
        when(iaasApi.listPublicIPs(eq(PROJECT_ID), eq("eu01"), any()))
                .thenThrow(forbiddenException);

        scraper.scrape();

        verify(accessIssueRegistry, times(1)).recordFailure(
                eq(PROJECT_ID.toString()),
                eq(PROJECT_NAME),
                eq(StackitConstants.RESOURCE_TYPE_PUBLIC_IP),
                eq("eu01"),
                eq(403),
                contains("User lacks publicip.admin permission")
        );
        verify(accessIssueRegistry, never()).recordSuccess(any(), any(), any(), any());
    }

    @Test
    public void testSuccessfulScrapeRegistersSuccess() throws Exception {
        final PublicIp ip = new PublicIp(null, UUID.randomUUID(), "193.148.160.20", null);
        final PublicIpListResponse response = new PublicIpListResponse();
        response.setItems(List.of(ip));

        when(iaasApi.listPublicIPs(eq(PROJECT_ID), eq("eu01"), any()))
                .thenReturn(response);

        scraper.scrape();

        verify(accessIssueRegistry, never()).recordFailure(any(), any(), any(), any(), anyInt(), any());
        verify(accessIssueRegistry, times(1)).recordSuccess(eq(PROJECT_ID.toString()), eq(PROJECT_NAME), eq(StackitConstants.RESOURCE_TYPE_PUBLIC_IP), eq("eu01"));
        verify(repository, atLeastOnce()).persistOrUpdate(any());
    }

    @Test
    public void testStructured404ProjectNotFoundInEu02RegistersServiceNotEnabledAndAllowsSoftDelete() throws Exception {
        when(sdkConfig.getRegions()).thenReturn(List.of("eu01", "eu02"));

        final UUID eu01Id = UUID.randomUUID();
        final PublicIp eu01Ip = new PublicIp(null, eu01Id, "193.148.160.20", null);
        final PublicIpListResponse eu01Response = new PublicIpListResponse();
        eu01Response.setItems(List.of(eu01Ip));

        final ApiException iaasProjectNotFound = new ApiException(
                "Not Found", 404, java.util.Map.of(), "{\"code\":404,\"msg\":\"resource not found: project\"}");
        when(iaasApi.listPublicIPs(eq(PROJECT_ID), eq("eu01"), any())).thenReturn(eu01Response);
        when(iaasApi.listPublicIPs(eq(PROJECT_ID), eq("eu02"), any())).thenThrow(iaasProjectNotFound);

        scraper.scrape();

        verify(accessIssueRegistry, times(1)).recordSuccess(PROJECT_ID.toString(), PROJECT_NAME, StackitConstants.RESOURCE_TYPE_PUBLIC_IP, "eu01");
        verify(accessIssueRegistry, times(1)).recordServiceNotEnabled(PROJECT_ID.toString(), PROJECT_NAME, StackitConstants.RESOURCE_TYPE_PUBLIC_IP, "eu02");
        verify(accessIssueRegistry, never()).recordFailure(any(), any(), any(), any(), anyInt(), any());
        verify(repository, times(1)).softDeleteMissing(eq(StackitConstants.RESOURCE_TYPE_PUBLIC_IP), eq(PROJECT_ID.toString()), eq(List.of(eu01Id.toString())));
    }

    @Test
    public void testGeneric404BodyIsNotServiceNotEnabled() throws Exception {
        final ApiException genericNotFound = new ApiException(
                "Not Found", 404, java.util.Map.of(), "{\"msg\":\"not found\"}");
        when(iaasApi.listPublicIPs(eq(PROJECT_ID), eq("eu01"), any()))
                .thenThrow(genericNotFound);

        scraper.scrape();

        verify(accessIssueRegistry, never()).recordServiceNotEnabled(any(), any(), any(), any());
        verify(accessIssueRegistry, never()).recordFailure(any(), any(), any(), any(), anyInt(), any());
        verify(accessIssueRegistry, never()).recordSuccess(any(), any(), any(), any());
        verify(repository, never()).softDeleteMissing(anyString(), anyString(), anyList());
    }
}
