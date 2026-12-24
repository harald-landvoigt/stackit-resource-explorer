package com.landvoigtit.stackit.resourceexplorer.network;

import cloud.stackit.sdk.alb.v2api.api.AlbApi;
import cloud.stackit.sdk.alb.v2api.model.ListLoadBalancersResponse;
import cloud.stackit.sdk.alb.v2api.model.LoadBalancer;
import cloud.stackit.sdk.core.exception.ApiException;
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
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class NetworkResourceScraperTest {

    private AlbApi albApi;
    private StackitProjectDiscoveryService projectDiscoveryService;
    private StackitResourceRepository repository;
    private Validator validator;
    private StackitSdkConfig sdkConfig;
    private AccessIssueRegistry accessIssueRegistry;
    private NetworkResourceScraper scraper;

    private static final UUID PROJECT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String PROJECT_NAME = "Test Project";

    @BeforeEach
    public void setUp() throws Exception {
        albApi = mock(AlbApi.class);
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

        scraper = new NetworkResourceScraper();
        setField(scraper, "albApi", albApi);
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
        when(albApi.listLoadBalancers(eq(PROJECT_ID.toString()), eq("eu01"), any(), any()))
                .thenThrow(disabledException);

        scraper.scrape();

        verify(accessIssueRegistry, never()).recordFailure(any(), any(), any(), any(), anyInt(), any());
        verify(accessIssueRegistry, never()).recordSuccess(any(), any(), any(), any());
        verify(accessIssueRegistry, times(1)).recordServiceNotEnabled(eq(PROJECT_ID.toString()), eq(PROJECT_NAME), eq(StackitConstants.RESOURCE_TYPE_NETWORK), eq("eu01"));
    }

    @Test
    public void testTruePermissionDeniedRegistersFailure() throws Exception {
        final ApiException forbiddenException = new ApiException(403, "403 Forbidden: User lacks loadbalancer.admin permission");
        when(albApi.listLoadBalancers(eq(PROJECT_ID.toString()), eq("eu01"), any(), any()))
                .thenThrow(forbiddenException);

        scraper.scrape();

        verify(accessIssueRegistry, times(1)).recordFailure(
                eq(PROJECT_ID.toString()),
                eq(PROJECT_NAME),
                eq(StackitConstants.RESOURCE_TYPE_NETWORK),
                eq("eu01"),
                eq(403),
                contains("User lacks loadbalancer.admin permission")
        );
        verify(accessIssueRegistry, never()).recordSuccess(any(), any(), any(), any());
    }

    @Test
    public void testSuccessfulScrapeRegistersSuccess() throws Exception {
        final LoadBalancer lb = new LoadBalancer();
        lb.setName("test-alb");
        final ListLoadBalancersResponse response = new ListLoadBalancersResponse();
        response.setLoadBalancers(List.of(lb));

        when(albApi.listLoadBalancers(eq(PROJECT_ID.toString()), eq("eu01"), any(), any()))
                .thenReturn(response);

        scraper.scrape();

        verify(accessIssueRegistry, never()).recordFailure(any(), any(), any(), any(), anyInt(), any());
        verify(accessIssueRegistry, times(1)).recordSuccess(eq(PROJECT_ID.toString()), eq(PROJECT_NAME), eq(StackitConstants.RESOURCE_TYPE_NETWORK), eq("eu01"));
        verify(repository, atLeastOnce()).persistOrUpdate(any());
    }

    @Test
    public void testScrapeFollowsNextPageIdAcrossAllPages() throws Exception {
        final LoadBalancer lb1 = new LoadBalancer();
        lb1.setName("alb-page-1");
        final ListLoadBalancersResponse page1 = new ListLoadBalancersResponse();
        page1.setLoadBalancers(List.of(lb1));
        page1.setNextPageId("page-2");

        final LoadBalancer lb2 = new LoadBalancer();
        lb2.setName("alb-page-2");
        final ListLoadBalancersResponse page2 = new ListLoadBalancersResponse();
        page2.setLoadBalancers(List.of(lb2));

        when(albApi.listLoadBalancers(eq(PROJECT_ID.toString()), eq("eu01"), any(), isNull())).thenReturn(page1);
        when(albApi.listLoadBalancers(eq(PROJECT_ID.toString()), eq("eu01"), any(), eq("page-2"))).thenReturn(page2);

        scraper.scrape();

        verify(albApi, times(1)).listLoadBalancers(eq(PROJECT_ID.toString()), eq("eu01"), eq(NetworkResourceScraper.ALB_PAGE_SIZE), isNull());
        verify(albApi, times(1)).listLoadBalancers(eq(PROJECT_ID.toString()), eq("eu01"), eq(NetworkResourceScraper.ALB_PAGE_SIZE), eq("page-2"));
        verify(repository, times(2)).persistOrUpdate(any());
    }

    @Test
    public void testRepeatedNextPageIdDoesNotLoopForever() throws Exception {
        final LoadBalancer lb = new LoadBalancer();
        lb.setName("alb-loop");
        final ListLoadBalancersResponse page = new ListLoadBalancersResponse();
        page.setLoadBalancers(List.of(lb));
        page.setNextPageId("same-page");

        when(albApi.listLoadBalancers(eq(PROJECT_ID.toString()), eq("eu01"), any(), any())).thenReturn(page);

        final List<LoadBalancer> all = scraper.listAllLoadBalancers(PROJECT_ID.toString(), "eu01");

        assertEquals(2, all.size());
        verify(albApi, times(2)).listLoadBalancers(eq(PROJECT_ID.toString()), eq("eu01"), any(), any());
    }
}
