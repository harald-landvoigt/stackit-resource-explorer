package com.landvoigtit.stackit.resourceexplorer.ske;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.landvoigtit.stackit.resourceexplorer.config.ResilientKeyFlowAuthenticator;
import com.landvoigtit.stackit.resourceexplorer.config.StackitConstants;
import lombok.extern.slf4j.Slf4j;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Resilient HTTP client for querying STACKIT Kubernetes Engine (SKE) v2 read-only endpoints
 * with exhaustive multi-style pagination support and loop/truncation safety guards.
 *
 * <p>Strictly read-only: never invokes credential or kubeconfig endpoints.
 */
@Slf4j
public class SkeApiClient {

    public static final int DEFAULT_PAGE_SIZE = 100;
    public static final int DEFAULT_MAX_PAGES = 10_000;

    private final OkHttpClient httpClient;
    private final String apiUrl;
    private final ObjectMapper objectMapper;
    private final int maxPages;

    /**
     * Signals that an SKE listing was truncated (e.g., repeated pagination cursor or safety page limit reached)
     * so callers do not mistakenly soft-delete live clusters on unscraped pages.
     */
    public static class TruncatedListingException extends IOException {
        public TruncatedListingException(final String message) {
            super(message);
        }
    }

    private record CursorInfo(String queryParam, String token) {}

    private static final class PagingState {
        final List<Map<String, Object>> allClusters = new ArrayList<>();
        final Set<String> seenClusterKeys = new HashSet<>();
        final Set<String> seenCursors = new HashSet<>();
        HttpUrl nextUrl;
        int pagesFetched = 0;
        int currentPage = 1;
        int currentOffset = 0;

        PagingState(final HttpUrl initialUrl) {
            this.nextUrl = initialUrl;
        }
    }

    private record NextPageTarget(
            String cursorParam,
            String cursorToken,
            Integer nextPage,
            String sizeParam,
            Integer pageSize,
            Integer nextOffset,
            Integer limit
    ) {
        HttpUrl buildUrl(final HttpUrl baseUrl) {
            final HttpUrl.Builder builder = baseUrl.newBuilder();
            if (cursorParam != null && cursorToken != null) {
                builder.addQueryParameter(cursorParam, cursorToken);
            } else if (nextOffset != null) {
                builder.addQueryParameter("offset", String.valueOf(nextOffset));
                if (limit != null && limit > 0) {
                    builder.addQueryParameter("limit", String.valueOf(limit));
                }
            } else if (nextPage != null) {
                builder.addQueryParameter("page", String.valueOf(nextPage));
                if (sizeParam != null && pageSize != null && pageSize > 0) {
                    builder.addQueryParameter(sizeParam, String.valueOf(pageSize));
                }
            }
            return builder.build();
        }
    }

    public SkeApiClient(final OkHttpClient httpClient, final String apiUrl) {
        this(httpClient, null, apiUrl, new ObjectMapper(), DEFAULT_MAX_PAGES);
    }

    public SkeApiClient(final OkHttpClient httpClient,
                        final ResilientKeyFlowAuthenticator authenticator,
                        final String apiUrl) {
        this(httpClient, authenticator, apiUrl, new ObjectMapper(), DEFAULT_MAX_PAGES);
    }

    public SkeApiClient(final OkHttpClient httpClient,
                        final ResilientKeyFlowAuthenticator authenticator,
                        final String apiUrl,
                        final ObjectMapper objectMapper) {
        this(httpClient, authenticator, apiUrl, objectMapper, DEFAULT_MAX_PAGES);
    }

    SkeApiClient(final OkHttpClient httpClient,
                 final ResilientKeyFlowAuthenticator authenticator,
                 final String apiUrl,
                 final ObjectMapper objectMapper,
                 final int maxPages) {
        if (httpClient == null) {
            throw new IllegalArgumentException("httpClient must not be null");
        }
        if (maxPages <= 0) {
            throw new IllegalArgumentException("maxPages must be positive");
        }
        this.httpClient = authenticator != null
                ? httpClient.newBuilder().authenticator(authenticator).build()
                : httpClient;
        final String rawUrl = (apiUrl != null && !apiUrl.isBlank()) ? apiUrl : StackitConstants.DEFAULT_SKE_API_URL;
        this.apiUrl = rawUrl.replaceAll("/+$", "");
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.maxPages = maxPages;
    }

    /**
     * Lists all SKE clusters for a project in a given region, following all pagination styles
     * (cursor/token, page-number, count-fallback, and offset/limit) until exhausted.
     *
     * @param projectId the STACKIT project UUID
     * @param region    the target region (defaults to {@link StackitConstants#DEFAULT_REGION} when blank)
     * @return deduplicated list of cluster payload maps
     * @throws IOException if the HTTP call fails or pagination is truncated by a loop/limit guard
     */
    public List<Map<String, Object>> listClusters(final String projectId, final String region) throws IOException {
        if (projectId == null || projectId.isBlank()) {
            throw new IllegalArgumentException("projectId must not be null or blank");
        }
        final String effectiveRegion = resolveEffectiveRegion(region);
        final HttpUrl baseUrl = buildClustersBaseUrl(projectId.trim(), effectiveRegion);
        final PagingState state = new PagingState(baseUrl);

        while (state.nextUrl != null) {
            if (state.pagesFetched >= maxPages) {
                log.warn("Stopped paging SKE clusters for project {} region {} after {} pages (safety limit).",
                        projectId, effectiveRegion, maxPages);
                throw new TruncatedListingException(
                        "SKE cluster listing exceeded maximum page limit of " + maxPages);
            }
            final Object responseObj = executeGetAndParse(state.nextUrl, "SKE clusters");
            state.pagesFetched++;
            if (!processPageResponse(responseObj, baseUrl, state, projectId, effectiveRegion)) {
                break;
            }
        }

        return state.allClusters;
    }

    private static String resolveEffectiveRegion(final String region) {
        return (region != null && !region.isBlank())
                ? region.trim().toLowerCase()
                : StackitConstants.DEFAULT_REGION;
    }

    @SuppressWarnings("unchecked")
    private boolean processPageResponse(final Object responseObj,
                                        final HttpUrl baseUrl,
                                        final PagingState state,
                                        final String projectId,
                                        final String effectiveRegion) throws TruncatedListingException {
        if (responseObj == null) {
            return false;
        }
        final List<Map<String, Object>> pageItems = extractClusters(responseObj);
        if (!(responseObj instanceof Map<?, ?> rawMap)) {
            appendUniqueClusters(pageItems, state.allClusters, state.seenClusterKeys);
            return false;
        }
        final Map<String, Object> responseMap = (Map<String, Object>) rawMap;
        final CursorInfo cursorInfo = extractCursorInfo(responseMap);
        validateCursorNotRepeated(cursorInfo, state, projectId, effectiveRegion);

        final int newItems = appendUniqueClusters(pageItems, state.allClusters, state.seenClusterKeys);
        if (state.pagesFetched > 1 && newItems == 0) {
            log.warn("SKE clusters API returned no new clusters on page {} for project {} region {}; stopping.",
                    state.pagesFetched, projectId, effectiveRegion);
            return false;
        }

        final NextPageTarget target = resolveNextPage(
                responseMap, cursorInfo, pageItems.size(), state.allClusters.size(), state.currentPage, state.currentOffset);
        return advanceState(target, baseUrl, state);
    }

    private void validateCursorNotRepeated(final CursorInfo cursorInfo,
                                           final PagingState state,
                                           final String projectId,
                                           final String effectiveRegion) throws TruncatedListingException {
        if (cursorInfo != null && !state.seenCursors.add(cursorInfo.token())) {
            log.warn("Detected repeated pagination cursor '{}' for SKE clusters in project {} region {}.",
                    cursorInfo.token(), projectId, effectiveRegion);
            throw new TruncatedListingException(
                    "Repeated SKE pagination cursor detected: " + cursorInfo.token());
        }
    }

    private boolean advanceState(final NextPageTarget target, final HttpUrl baseUrl, final PagingState state) {
        if (target == null) {
            state.nextUrl = null;
            return false;
        }
        if (target.nextPage() != null) {
            state.currentPage = target.nextPage();
        }
        if (target.nextOffset() != null) {
            state.currentOffset = target.nextOffset();
        }
        state.nextUrl = target.buildUrl(baseUrl);
        return true;
    }

    /**
     * Fetches a single SKE cluster detail payload for a project, region, and cluster name.
     *
     * @param projectId   the STACKIT project UUID
     * @param region      the target region (defaults to {@link StackitConstants#DEFAULT_REGION} when blank)
     * @param clusterName the SKE cluster name
     * @return the cluster payload map, or an empty map when absent
     * @throws IOException if the HTTP request fails
     */
    public Map<String, Object> getCluster(final String projectId,
                                          final String region,
                                          final String clusterName) throws IOException {
        if (projectId == null || projectId.isBlank()) {
            throw new IllegalArgumentException("projectId must not be null or blank");
        }
        if (clusterName == null || clusterName.isBlank()) {
            throw new IllegalArgumentException("clusterName must not be null or blank");
        }
        final String effectiveRegion = (region != null && !region.isBlank())
                ? region.trim().toLowerCase()
                : StackitConstants.DEFAULT_REGION;
        final HttpUrl url = buildClustersBaseUrl(projectId.trim(), effectiveRegion)
                .newBuilder()
                .addPathSegment(clusterName.trim())
                .build();

        final Object responseObj = executeGetAndParse(url, "SKE cluster " + clusterName);
        return unwrapSingleCluster(responseObj);
    }

    private HttpUrl buildClustersBaseUrl(final String projectId, final String region) {
        final HttpUrl parsed = HttpUrl.parse(apiUrl);
        if (parsed == null) {
            throw new IllegalArgumentException("Invalid SKE API base URL: " + apiUrl);
        }
        return parsed.newBuilder()
                .addPathSegment("v2")
                .addPathSegment("projects")
                .addPathSegment(projectId)
                .addPathSegment("regions")
                .addPathSegment(region)
                .addPathSegment("clusters")
                .build();
    }

    private Object executeGetAndParse(final HttpUrl url, final String resourceDescription) throws IOException {
        if (url == null) {
            throw new IllegalArgumentException("URL cannot be null");
        }
        final Request request = new Request.Builder().url(url).get().build();

        try (final Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                final String errorBody = response.body() != null ? response.body().string() : "";
                throw new IOException(String.format("Failed to fetch %s: HTTP %d %s - Response body: %s",
                        resourceDescription, response.code(), response.message(), errorBody));
            }
            if (response.body() == null) {
                return null;
            }
            final String bodyString = response.body().string().trim();
            if (bodyString.isEmpty()) {
                return null;
            }
            if (bodyString.startsWith("[")) {
                return objectMapper.readValue(bodyString, new TypeReference<List<Map<String, Object>>>() {});
            }
            return objectMapper.readValue(bodyString, new TypeReference<Map<String, Object>>() {});
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractClusters(final Object responseObj) {
        if (responseObj instanceof List<?> list) {
            return convertMapList(list);
        }
        if (responseObj instanceof Map<?, ?> map) {
            for (final String key : List.of("items", "clusters")) {
                final Object val = map.get(key);
                if (val instanceof List<?> list) {
                    return convertMapList(list);
                }
            }
        }
        return Collections.emptyList();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> convertMapList(final List<?> rawList) {
        final List<Map<String, Object>> result = new ArrayList<>();
        for (final Object item : rawList) {
            if (item instanceof Map<?, ?> itemMap) {
                result.add((Map<String, Object>) itemMap);
            }
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> unwrapSingleCluster(final Object responseObj) {
        if (responseObj instanceof Map<?, ?> rawMap) {
            final Map<String, Object> map = (Map<String, Object>) rawMap;
            if (map.get("item") instanceof Map<?, ?> itemMap) {
                return (Map<String, Object>) itemMap;
            }
            return map;
        }
        return Collections.emptyMap();
    }

    private int appendUniqueClusters(final List<Map<String, Object>> pageItems,
                                     final List<Map<String, Object>> allClusters,
                                     final Set<String> seenClusterKeys) {
        int added = 0;
        for (final Map<String, Object> item : pageItems) {
            final String key = clusterKeyOf(item);
            if (key == null || seenClusterKeys.add(key)) {
                allClusters.add(item);
                added++;
            }
        }
        return added;
    }

    private static String clusterKeyOf(final Map<String, Object> item) {
        if (item == null) {
            return null;
        }
        final Object keyObj = item.get("name") != null
                ? item.get("name")
                : (item.get("id") != null ? item.get("id") : item.get("clusterId"));
        if (keyObj == null) {
            return null;
        }
        final String key = keyObj.toString().trim();
        return key.isEmpty() ? null : key;
    }

    private NextPageTarget resolveNextPage(final Map<String, Object> responseMap,
                                           final CursorInfo cursorInfo,
                                           final int pageItemCount,
                                           final int totalCollected,
                                           final int currentPage,
                                           final int currentOffset) {
        if (cursorInfo != null) {
            return new NextPageTarget(cursorInfo.queryParam(), cursorInfo.token(), null, null, null, null, null);
        }
        if (pageItemCount == 0) {
            return null;
        }
        final Map<String, Object> paginationMap = extractNestedMap(responseMap, "pagination");
        final NextPageTarget offsetTarget = resolveOffsetPaging(
                responseMap, paginationMap, pageItemCount, totalCollected, currentOffset);
        if (offsetTarget != null) {
            return offsetTarget;
        }
        return resolvePageNumberPaging(responseMap, paginationMap, pageItemCount, totalCollected, currentPage);
    }

    private CursorInfo extractCursorInfo(final Map<String, Object> responseMap) {
        final Map<String, Object> paginationMap = extractNestedMap(responseMap, "pagination");
        final CursorInfo topLevel = findCursorInMap(responseMap);
        return topLevel != null ? topLevel : findCursorInMap(paginationMap);
    }

    private CursorInfo findCursorInMap(final Map<String, Object> map) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        final String nextPageId = asNonBlankString(map.get("nextPageId"));
        if (nextPageId != null) {
            return new CursorInfo("pageId", nextPageId);
        }
        final String nextPageToken = asNonBlankString(map.get("nextPageToken"));
        if (nextPageToken != null) {
            return new CursorInfo("pageToken", nextPageToken);
        }
        final String nextCursor = asNonBlankString(map.get("nextCursor"));
        if (nextCursor != null) {
            return new CursorInfo("cursor", nextCursor);
        }
        final String cursor = asNonBlankString(map.get("cursor"));
        return cursor != null ? new CursorInfo("cursor", cursor) : null;
    }

    private NextPageTarget resolveOffsetPaging(final Map<String, Object> responseMap,
                                               final Map<String, Object> paginationMap,
                                               final int pageItemCount,
                                               final int totalCollected,
                                               final int currentOffset) {
        final Integer nextOffset = firstPositiveInt(responseMap, paginationMap, "nextOffset");
        final Integer limit = firstPositiveInt(responseMap, paginationMap, "limit");
        if (nextOffset != null && nextOffset > currentOffset) {
            return new NextPageTarget(null, null, null, null, null, nextOffset, limit);
        }
        if (limit == null) {
            return null;
        }
        final Integer totalCount = extractTotalCount(responseMap, paginationMap);
        if (totalCount != null && totalCount > totalCollected) {
            return new NextPageTarget(null, null, null, null, null, currentOffset + pageItemCount, limit);
        }
        if (totalCount == null && pageItemCount >= limit) {
            return new NextPageTarget(null, null, null, null, null, currentOffset + pageItemCount, limit);
        }
        return null;
    }

    private NextPageTarget resolvePageNumberPaging(final Map<String, Object> responseMap,
                                                   final Map<String, Object> paginationMap,
                                                   final int pageItemCount,
                                                   final int totalCollected,
                                                   final int currentPage) {
        final Integer totalPages = firstPositiveInt(responseMap, paginationMap, "totalPages");
        final Integer totalCount = extractTotalCount(responseMap, paginationMap);
        final boolean hasMoreByPages = totalPages != null && totalPages > currentPage;
        final boolean hasMoreByCount = totalCount != null && totalCount > totalCollected;
        if (!hasMoreByPages && !hasMoreByCount) {
            return null;
        }
        final String sizeParam = resolvePageSizeParamName(responseMap, paginationMap);
        final int effectiveSize = resolvePageSizeValue(responseMap, paginationMap, pageItemCount);
        return new NextPageTarget(null, null, currentPage + 1, sizeParam, effectiveSize, null, null);
    }

    private String resolvePageSizeParamName(final Map<String, Object> responseMap,
                                            final Map<String, Object> paginationMap) {
        if (hasPositiveInt(responseMap, paginationMap, "pageSize")
                || hasPositiveInt(responseMap, paginationMap, "itemsPerPage")) {
            return "pageSize";
        }
        if (hasPositiveInt(responseMap, paginationMap, "size")) {
            return "size";
        }
        return "pageSize";
    }

    private int resolvePageSizeValue(final Map<String, Object> responseMap,
                                     final Map<String, Object> paginationMap,
                                     final int pageItemCount) {
        final Integer echoed = firstPositiveInt(responseMap, paginationMap, "pageSize", "itemsPerPage", "size");
        if (echoed != null) {
            return echoed;
        }
        return pageItemCount > 0 ? Math.max(pageItemCount, DEFAULT_PAGE_SIZE) : DEFAULT_PAGE_SIZE;
    }

    private Integer extractTotalCount(final Map<String, Object> responseMap,
                                      final Map<String, Object> paginationMap) {
        return firstNonNegativeInt(responseMap, paginationMap, "totalItems", "totalRows", "count", "total");
    }

    private boolean hasPositiveInt(final Map<String, Object> primary,
                                   final Map<String, Object> secondary,
                                   final String key) {
        return firstPositiveInt(primary, secondary, key) != null;
    }

    private Integer firstPositiveInt(final Map<String, Object> primary,
                                     final Map<String, Object> secondary,
                                     final String... keys) {
        final Integer val = firstNonNegativeInt(primary, secondary, keys);
        return (val != null && val > 0) ? val : null;
    }

    private Integer firstNonNegativeInt(final Map<String, Object> primary,
                                        final Map<String, Object> secondary,
                                        final String... keys) {
        for (final String key : keys) {
            final Integer p = asNonNegativeInt(primary != null ? primary.get(key) : null);
            if (p != null) {
                return p;
            }
            final Integer s = asNonNegativeInt(secondary != null ? secondary.get(key) : null);
            if (s != null) {
                return s;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> extractNestedMap(final Map<String, Object> parent, final String key) {
        if (parent == null) {
            return Collections.emptyMap();
        }
        final Object nested = parent.get(key);
        if (nested instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Collections.emptyMap();
    }

    private static Integer asNonNegativeInt(final Object obj) {
        if (obj instanceof Number num) {
            final int val = num.intValue();
            return val >= 0 ? val : null;
        }
        if (obj != null) {
            try {
                final int val = Integer.parseInt(obj.toString().trim());
                return val >= 0 ? val : null;
            } catch (final NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String asNonBlankString(final Object obj) {
        if (obj == null) {
            return null;
        }
        final String str = obj.toString().trim();
        return str.isEmpty() ? null : str;
    }
}
