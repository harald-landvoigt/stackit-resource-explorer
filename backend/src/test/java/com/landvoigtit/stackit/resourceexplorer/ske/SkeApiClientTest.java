package com.landvoigtit.stackit.resourceexplorer.ske;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.landvoigtit.stackit.resourceexplorer.config.ResilientKeyFlowAuthenticator;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

public class SkeApiClientTest {

    private static Response jsonResponse(final Request request, final int code, final String message, final String json) {
        return new Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(message)
                .body(ResponseBody.create(json, MediaType.parse("application/json")))
                .build();
    }

    @Test
    public void testListClustersUnpagedItemsPayloadWithNoQueryParams() throws IOException {
        final List<String> requestedUrls = new ArrayList<>();

        final OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    final Request request = chain.request();
                    requestedUrls.add(request.url().toString());
                    final String json = """
                            {
                              "items": [
                                {"name": "cluster-alpha", "kubernetes": {"version": "1.30.2"}},
                                {"name": "cluster-beta", "kubernetes": {"version": "1.29.8"}}
                              ]
                            }
                            """;
                    return jsonResponse(request, 200, "OK", json);
                })
                .build();

        final SkeApiClient apiClient = new SkeApiClient(client, "https://ske.mock.local/");
        final List<Map<String, Object>> clusters = apiClient.listClusters("proj-123", "eu01");

        assertNotNull(clusters);
        assertEquals(2, clusters.size());
        assertEquals("cluster-alpha", clusters.get(0).get("name"));
        assertEquals("cluster-beta", clusters.get(1).get("name"));
        assertEquals(1, requestedUrls.size());
        assertEquals("https://ske.mock.local/v2/projects/proj-123/regions/eu01/clusters", requestedUrls.get(0));
    }

    @Test
    public void testListClustersClustersKeyAndBareArrayFallbacks() throws IOException {
        final OkHttpClient clustersKeyClient = new OkHttpClient.Builder()
                .addInterceptor(chain -> jsonResponse(chain.request(), 200, "OK",
                        "{\"clusters\": [{\"name\": \"legacy-cluster\"}]}"))
                .build();

        final List<Map<String, Object>> fromClustersKey =
                new SkeApiClient(clustersKeyClient, "https://ske.mock.local").listClusters("proj-1", "eu02");
        assertEquals(1, fromClustersKey.size());
        assertEquals("legacy-cluster", fromClustersKey.get(0).get("name"));

        final OkHttpClient bareArrayClient = new OkHttpClient.Builder()
                .addInterceptor(chain -> jsonResponse(chain.request(), 200, "OK",
                        "[{\"name\": \"array-cluster\"}]"))
                .build();

        final List<Map<String, Object>> fromArray =
                new SkeApiClient(bareArrayClient, "https://ske.mock.local").listClusters("proj-1", "eu01");
        assertEquals(1, fromArray.size());
        assertEquals("array-cluster", fromArray.get(0).get("name"));
    }

    @Test
    public void testListClustersCursorAndTokenPagination() throws IOException {
        final List<String> requestedUrls = new ArrayList<>();

        final OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    final Request request = chain.request();
                    requestedUrls.add(request.url().toString());
                    final String token = request.url().queryParameter("pageToken");
                    final String json;
                    if (token == null) {
                        json = "{\"items\": [{\"name\": \"c1\"}], \"nextPageToken\": \"tok-2\"}";
                    } else if ("tok-2".equals(token)) {
                        json = "{\"items\": [{\"name\": \"c2\"}], \"nextPageToken\": \"tok-3\"}";
                    } else {
                        json = "{\"items\": [{\"name\": \"c3\"}], \"nextPageToken\": \"\"}";
                    }
                    return jsonResponse(request, 200, "OK", json);
                })
                .build();

        final SkeApiClient apiClient = new SkeApiClient(client, "https://ske.mock.local");
        final List<Map<String, Object>> clusters = apiClient.listClusters("proj-1", "eu01");

        assertEquals(3, clusters.size());
        assertEquals(List.of("c1", "c2", "c3"), clusters.stream().map(c -> c.get("name")).toList());
        assertEquals(3, requestedUrls.size());
        assertTrue(requestedUrls.get(1).contains("pageToken=tok-2"));
        assertTrue(requestedUrls.get(2).contains("pageToken=tok-3"));
    }

    @Test
    public void testListClustersNextPageIdPagination() throws IOException {
        final List<String> requestedUrls = new ArrayList<>();

        final OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    final Request request = chain.request();
                    requestedUrls.add(request.url().toString());
                    final String pageId = request.url().queryParameter("pageId");
                    final String json = pageId == null
                            ? "{\"items\": [{\"name\": \"c1\"}], \"nextPageId\": \"pid-2\"}"
                            : "{\"items\": [{\"name\": \"c2\"}]}";
                    return jsonResponse(request, 200, "OK", json);
                })
                .build();

        final SkeApiClient apiClient = new SkeApiClient(client, "https://ske.mock.local");
        final List<Map<String, Object>> clusters = apiClient.listClusters("proj-1", "eu02");

        assertEquals(2, clusters.size());
        assertEquals(2, requestedUrls.size());
        assertTrue(requestedUrls.get(1).contains("pageId=pid-2"));
    }

    @Test
    public void testListClustersRepeatedCursorThrowsTruncatedListingException() {
        final OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    final Request request = chain.request();
                    final String token = request.url().queryParameter("pageToken");
                    final String json = token == null
                            ? "{\"items\": [{\"name\": \"c1\"}], \"nextPageToken\": \"stuck-cursor\"}"
                            : "{\"items\": [{\"name\": \"c2\"}], \"nextPageToken\": \"stuck-cursor\"}";
                    return jsonResponse(request, 200, "OK", json);
                })
                .build();

        final SkeApiClient apiClient = new SkeApiClient(client, "https://ske.mock.local");
        final SkeApiClient.TruncatedListingException ex = assertThrows(
                SkeApiClient.TruncatedListingException.class,
                () -> apiClient.listClusters("proj-1", "eu01"));
        assertTrue(ex.getMessage().contains("stuck-cursor"));
    }

    @Test
    public void testListClustersPageNumberPagination() throws IOException {
        final List<String> requestedUrls = new ArrayList<>();

        final OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    final Request request = chain.request();
                    requestedUrls.add(request.url().toString());
                    final String page = request.url().queryParameter("page");
                    final String json = page == null || "1".equals(page)
                            ? "{\"items\": [{\"name\": \"c1\"}], \"pagination\": {\"page\": 1, \"size\": 1, \"totalPages\": 2}}"
                            : "{\"items\": [{\"name\": \"c2\"}], \"pagination\": {\"page\": 2, \"size\": 1, \"totalPages\": 2}}";
                    return jsonResponse(request, 200, "OK", json);
                })
                .build();

        final SkeApiClient apiClient = new SkeApiClient(client, "https://ske.mock.local");
        final List<Map<String, Object>> clusters = apiClient.listClusters("proj-1", "eu01");

        assertEquals(2, clusters.size());
        assertEquals(2, requestedUrls.size());
        assertTrue(requestedUrls.get(1).contains("page=2"));
        assertTrue(requestedUrls.get(1).contains("size=1"));
    }

    @Test
    public void testListClustersCountFallbackPagination() throws IOException {
        final List<String> requestedUrls = new ArrayList<>();

        final OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    final Request request = chain.request();
                    requestedUrls.add(request.url().toString());
                    final String page = request.url().queryParameter("page");
                    final String json = page == null || "1".equals(page)
                            ? "{\"items\": [{\"name\": \"c1\"}], \"totalItems\": 2}"
                            : "{\"items\": [{\"name\": \"c2\"}], \"totalItems\": 2}";
                    return jsonResponse(request, 200, "OK", json);
                })
                .build();

        final SkeApiClient apiClient = new SkeApiClient(client, "https://ske.mock.local");
        final List<Map<String, Object>> clusters = apiClient.listClusters("proj-1", "eu01");

        assertEquals(2, clusters.size());
        assertEquals(2, requestedUrls.size());
        assertTrue(requestedUrls.get(1).contains("page=2"));
        assertFalse(requestedUrls.get(1).contains("pageSize="));
    }

    @Test
    public void testListClustersOffsetLimitPagination() throws IOException {
        final List<String> requestedUrls = new ArrayList<>();

        final OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    final Request request = chain.request();
                    requestedUrls.add(request.url().toString());
                    final String offset = request.url().queryParameter("offset");
                    final String json;
                    if (offset == null || "0".equals(offset)) {
                        json = "{\"items\": [{\"name\": \"c1\"}, {\"name\": \"c2\"}], \"limit\": 2, \"total\": 3}";
                    } else {
                        json = "{\"items\": [{\"name\": \"c3\"}], \"limit\": 2, \"total\": 3}";
                    }
                    return jsonResponse(request, 200, "OK", json);
                })
                .build();

        final SkeApiClient apiClient = new SkeApiClient(client, "https://ske.mock.local");
        final List<Map<String, Object>> clusters = apiClient.listClusters("proj-1", "eu01");

        assertEquals(3, clusters.size());
        assertEquals(2, requestedUrls.size());
        assertTrue(requestedUrls.get(1).contains("offset=2"));
        assertTrue(requestedUrls.get(1).contains("limit=2"));
    }

    @Test
    public void testListClustersIgnoredPageGuardDeduplicatesAndStops() throws IOException {
        final List<String> requestedUrls = new ArrayList<>();

        final OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    final Request request = chain.request();
                    requestedUrls.add(request.url().toString());
                    // Always returns page 1 item regardless of ?page=2
                    final String json = "{\"items\": [{\"name\": \"c1\"}], \"totalPages\": 5}";
                    return jsonResponse(request, 200, "OK", json);
                })
                .build();

        final SkeApiClient apiClient = new SkeApiClient(client, "https://ske.mock.local");
        final List<Map<String, Object>> clusters = apiClient.listClusters("proj-1", "eu01");

        assertEquals(1, clusters.size());
        assertEquals("c1", clusters.get(0).get("name"));
        assertEquals(2, requestedUrls.size());
    }

    @Test
    public void testListClustersMaxPagesExceededThrowsTruncatedListingException() {
        final OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    final Request request = chain.request();
                    final String page = request.url().queryParameter("page");
                    final int pageNum = page != null ? Integer.parseInt(page) : 1;
                    final String json = String.format(
                            "{\"items\": [{\"name\": \"cluster-%d\"}], \"totalPages\": 10}", pageNum);
                    return jsonResponse(request, 200, "OK", json);
                })
                .build();

        final SkeApiClient apiClient = new SkeApiClient(client, null, "https://ske.mock.local", new ObjectMapper(), 2);
        final SkeApiClient.TruncatedListingException ex = assertThrows(
                SkeApiClient.TruncatedListingException.class,
                () -> apiClient.listClusters("proj-1", "eu01"));
        assertTrue(ex.getMessage().contains("maximum page limit"));
    }

    @Test
    public void testGetClusterPathEncodingAndUnwrapping() throws IOException {
        final List<String> requestedUrls = new ArrayList<>();

        final OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    final Request request = chain.request();
                    requestedUrls.add(request.url().toString());
                    return jsonResponse(request, 200, "OK",
                            "{\"item\": {\"name\": \"prod cluster\", \"kubernetes\": {\"version\": \"1.30.2\"}}}");
                })
                .build();

        final ResilientKeyFlowAuthenticator authMock = mock(ResilientKeyFlowAuthenticator.class);
        final SkeApiClient apiClient = new SkeApiClient(client, authMock, "https://ske.mock.local");
        final Map<String, Object> cluster = apiClient.getCluster("proj-1", "eu02", "prod cluster");

        assertEquals("prod cluster", cluster.get("name"));
        assertEquals(1, requestedUrls.size());
        assertEquals("https://ske.mock.local/v2/projects/proj-1/regions/eu02/clusters/prod%20cluster",
                requestedUrls.get(0));
    }

    @Test
    public void testErrorResponsesAndValidation() {
        final OkHttpClient forbiddenClient = new OkHttpClient.Builder()
                .addInterceptor(chain -> jsonResponse(chain.request(), 403, "Forbidden", "{\"message\":\"denied\"}"))
                .build();

        final SkeApiClient apiClient = new SkeApiClient(forbiddenClient, "https://ske.mock.local");
        final IOException ioEx = assertThrows(IOException.class, () -> apiClient.listClusters("proj-1", "eu01"));
        assertTrue(ioEx.getMessage().contains("HTTP 403"));

        assertThrows(IllegalArgumentException.class, () -> new SkeApiClient(null, "https://ske.mock.local"));
        assertThrows(IllegalArgumentException.class, () -> apiClient.listClusters(" ", "eu01"));
        assertThrows(IllegalArgumentException.class, () -> apiClient.getCluster("proj-1", "eu01", ""));
    }
}
