package com.landvoigtit.stackit.resourceexplorer.config;

import java.util.List;
import java.util.Locale;

/**
 * Centralized constant definitions for STACKIT API endpoints, resource types, and default configuration values.
 */
public final class StackitConstants {

    private StackitConstants() {
        // Utility class; prevent instantiation
    }

    // Default API Base URLs
    public static final String DEFAULT_AUTHORIZATION_API_URL = "https://authorization.api.stackit.cloud";
    public static final String DEFAULT_SERVICE_ACCOUNT_API_URL = "https://service-account.api.stackit.cloud";
    public static final String DEFAULT_COST_API_URL = "https://cost.api.stackit.cloud";
    public static final String DEFAULT_BILLING_API_URL = DEFAULT_COST_API_URL;
    public static final String DEFAULT_DNS_API_URL = "https://dns.api.stackit.cloud";
    public static final String DEFAULT_SKE_API_URL = "https://ske.api.stackit.cloud";

    // API Path Templates
    public static final String IAM_MEMBERS_PATH_TEMPLATE = "/v2/project/%s/members";
    public static final String IAM_SERVICE_ACCOUNTS_PATH_TEMPLATE = "/v2/projects/%s/service-accounts";
    public static final String IAM_SERVICE_ACCOUNT_KEYS_PATH_TEMPLATE = "/v2/projects/%s/service-accounts/%s/keys";
    public static final String IAM_SERVICE_ACCOUNT_TOKENS_PATH_TEMPLATE = "/v2/projects/%s/service-accounts/%s/tokens";
    public static final String COST_PROJECTS_PATH_TEMPLATE = "/v3/costs/%s";
    public static final String BILLING_PROJECT_INVOICES_PATH_TEMPLATE = "/v1/projects/%s/invoices";
    public static final String BILLING_ORG_INVOICES_PATH_TEMPLATE = "/v1/organizations/%s/invoices";
    public static final String DNS_ZONES_PATH_TEMPLATE = "/v1/projects/%s/zones";
    public static final String DNS_RECORD_SETS_PATH_TEMPLATE = "/v1/projects/%s/zones/%s/rrsets";
    public static final String SKE_CLUSTERS_PATH_TEMPLATE = "/v2/projects/%s/regions/%s/clusters";
    public static final String SKE_CLUSTER_DETAIL_PATH_TEMPLATE = "/v2/projects/%s/regions/%s/clusters/%s";

    // Full URL Templates (using default base URLs)
    public static final String IAM_MEMBERS_URL_TEMPLATE = DEFAULT_AUTHORIZATION_API_URL + IAM_MEMBERS_PATH_TEMPLATE;
    public static final String IAM_SERVICE_ACCOUNTS_URL_TEMPLATE = DEFAULT_SERVICE_ACCOUNT_API_URL + IAM_SERVICE_ACCOUNTS_PATH_TEMPLATE;

    // Authentication Schemes & Descriptions
    public static final String AUTH_FLOW_TOKEN_DEPRECATED = "Token Flow (Deprecated)";
    public static final String AUTH_FLOW_KEY_FLOW = "Key Flow";
    public static final String AUTH_FLOW_OIDC = "OIDC / Enterprise SSO";
    public static final String AUTH_FLOW_PLATFORM_MANAGED = "Platform Managed (Internal)";
    public static final String TOKEN_FLOW_DEPRECATED_DESCRIPTION = "The legacy model where a long-lived, static API secret acted directly as a bearer token.";

    // Resource Types
    public static final String RESOURCE_TYPE_COMPUTE = "compute";
    public static final String RESOURCE_TYPE_STORAGE = "storage";
    public static final String RESOURCE_TYPE_NETWORK = "network";
    public static final String RESOURCE_TYPE_NETWORK_VPC = "network-vpc";
    public static final String RESOURCE_TYPE_VMDISKS = "vmdisks";
    public static final String RESOURCE_TYPE_IAM = "iam";
    public static final String RESOURCE_TYPE_BILLING = "billing";
    public static final String RESOURCE_TYPE_BILLING_ORG = "billing-org";
    public static final String RESOURCE_TYPE_PUBLIC_IP = "public-ip";
    public static final String RESOURCE_TYPE_DNS_ZONE = "dns-zone";
    public static final String RESOURCE_TYPE_DNS_RECORD_SET = "dns-record-set";
    public static final String RESOURCE_TYPE_DATABASE = "database";
    public static final String RESOURCE_TYPE_SKE = "ske";

    // Default Regions
    public static final String REGION_EU01 = "eu01";
    public static final String REGION_EU02 = "eu02";
    public static final String GLOBAL_REGION = "global";
    public static final String DEFAULT_REGION = REGION_EU01;
    public static final String ALB_DEFAULT_REGION = REGION_EU01;
    public static final List<String> DEFAULT_REGIONS = List.of(REGION_EU01, REGION_EU02);

    // Status Values
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_AVAILABLE = "AVAILABLE";
    public static final String STATUS_DELETED = "DELETED";

    // Role & Domain Constants
    public static final String ROLE_SERVICE_ACCOUNT = "service-account";
    public static final String STORAGE_CLASS_STANDARD = "standard";
    public static final String UNKNOWN_PROJECT_ID = "unknown";

    /**
     * Normalizes a region or availability zone string to canonical STACKIT region (eu01, eu02, or global).
     *
     * @param rawRegion the raw region or availability zone string
     * @return the normalized canonical region identifier
     */
    public static String normalizeRegion(final String rawRegion) {
        if (rawRegion == null || rawRegion.isBlank()) {
            return GLOBAL_REGION;
        }
        final String trimmed = rawRegion.trim().toLowerCase();
        if (trimmed.startsWith("eu01") || "eu-central-1".equals(trimmed) || "eu-01".equals(trimmed)) {
            return REGION_EU01;
        }
        if (trimmed.startsWith("eu02") || "eu-02".equals(trimmed)) {
            return REGION_EU02;
        }
        if ("global".equals(trimmed)) {
            return GLOBAL_REGION;
        }
        return trimmed;
    }

    /**
     * Formats the member access URL for a given project ID using the default authorization base URL.
     *
     * @param projectId the project UUID string
     * @return the complete URL to query project members
     */
    public static String formatMembersUrl(final String projectId) {
        return String.format(IAM_MEMBERS_URL_TEMPLATE, projectId);
    }

    /**
     * Formats the member access URL for a given base URL and project ID.
     *
     * @param baseUrl   the authorization API base URL
     * @param projectId the project UUID string
     * @return the complete URL to query project members
     */
    public static String formatMembersUrl(final String baseUrl, final String projectId) {
        final String base = (baseUrl != null && !baseUrl.isBlank()) ? baseUrl : DEFAULT_AUTHORIZATION_API_URL;
        return base + String.format(IAM_MEMBERS_PATH_TEMPLATE, projectId);
    }

    /**
     * Formats the service accounts URL for a given project ID using the default service account base URL.
     *
     * @param projectId the project UUID string
     * @return the complete URL to query project service accounts
     */
    public static String formatServiceAccountsUrl(final String projectId) {
        return String.format(IAM_SERVICE_ACCOUNTS_URL_TEMPLATE, projectId);
    }

    /**
     * Formats the service accounts URL for a given base URL and project ID.
     *
     * @param baseUrl   the service accounts API base URL
     * @param projectId the project UUID string
     * @return the complete URL to query project service accounts
     */
    public static String formatServiceAccountsUrl(final String baseUrl, final String projectId) {
        final String base = (baseUrl != null && !baseUrl.isBlank()) ? baseUrl : DEFAULT_SERVICE_ACCOUNT_API_URL;
        return base + String.format(IAM_SERVICE_ACCOUNTS_PATH_TEMPLATE, projectId);
    }

    public static String formatServiceAccountKeysUrl(final String baseUrl, final String projectId, final String serviceAccountId) {
        final String base = (baseUrl != null && !baseUrl.isBlank()) ? baseUrl : DEFAULT_SERVICE_ACCOUNT_API_URL;
        return base + String.format(IAM_SERVICE_ACCOUNT_KEYS_PATH_TEMPLATE, projectId, serviceAccountId);
    }

    public static String formatServiceAccountTokensUrl(final String baseUrl, final String projectId, final String serviceAccountId) {
        final String base = (baseUrl != null && !baseUrl.isBlank()) ? baseUrl : DEFAULT_SERVICE_ACCOUNT_API_URL;
        return base + String.format(IAM_SERVICE_ACCOUNT_TOKENS_PATH_TEMPLATE, projectId, serviceAccountId);
    }

    /**
     * Formats the relative endpoint path to fetch invoices for a given project ID.
     *
     * @param projectId the project UUID string
     * @return the endpoint path
     */
    public static String formatProjectInvoicesPath(final String projectId) {
        return String.format(BILLING_PROJECT_INVOICES_PATH_TEMPLATE, projectId);
    }

    /**
     * Formats the relative endpoint path to fetch invoices for a given organization ID.
     *
     * @param orgId the organization UUID string
     * @return the endpoint path
     */
    public static String formatOrgInvoicesPath(final String orgId) {
        return String.format(BILLING_ORG_INVOICES_PATH_TEMPLATE, orgId);
    }

    /**
     * Formats the relative endpoint path to fetch DNS zones for a given project ID.
     *
     * @param projectId the project UUID string
     * @return the endpoint path
     */
    public static String formatDnsZonesPath(final String projectId) {
        return String.format(DNS_ZONES_PATH_TEMPLATE, projectId);
    }

    /**
     * Formats the relative endpoint path to fetch DNS record sets for a given project ID and zone ID.
     *
     * @param projectId the project UUID string
     * @param zoneId the DNS zone UUID string
     * @return the endpoint path
     */
    public static String formatDnsRecordSetsPath(final String projectId, final String zoneId) {
        return String.format(DNS_RECORD_SETS_PATH_TEMPLATE, projectId, zoneId);
    }

    /**
     * Formats the full URL to fetch DNS zones for a given project ID.
     *
     * @param baseUrl the DNS API base URL (or null for default)
     * @param projectId the project UUID string
     * @return the full URL
     */
    public static String formatDnsZonesUrl(final String baseUrl, final String projectId) {
        final String base = (baseUrl != null && !baseUrl.isBlank()) ? baseUrl.replaceAll("/+$", "") : DEFAULT_DNS_API_URL;
        return base + formatDnsZonesPath(projectId);
    }

    /**
     * Formats the full URL to fetch DNS zones for a given project ID using the default DNS API base URL.
     *
     * @param projectId the project UUID string
     * @return the full URL
     */
    public static String formatDnsZonesUrl(final String projectId) {
        return formatDnsZonesUrl(DEFAULT_DNS_API_URL, projectId);
    }

    /**
     * Formats the full URL to fetch DNS record sets for a given project ID and zone ID.
     *
     * @param baseUrl the DNS API base URL (or null for default)
     * @param projectId the project UUID string
     * @param zoneId the DNS zone UUID string
     * @return the full URL
     */
    public static String formatDnsRecordSetsUrl(final String baseUrl, final String projectId, final String zoneId) {
        final String base = (baseUrl != null && !baseUrl.isBlank()) ? baseUrl.replaceAll("/+$", "") : DEFAULT_DNS_API_URL;
        return base + formatDnsRecordSetsPath(projectId, zoneId);
    }

    /**
     * Formats the full URL to fetch DNS record sets for a given project ID and zone ID using the default DNS API base URL.
     *
     * @param projectId the project UUID string
     * @param zoneId the DNS zone UUID string
     * @return the full URL
     */
    public static String formatDnsRecordSetsUrl(final String projectId, final String zoneId) {
        return formatDnsRecordSetsUrl(DEFAULT_DNS_API_URL, projectId, zoneId);
    }

    /**
     * Formats the relative endpoint path to list SKE clusters for a project and region.
     *
     * @param projectId the project UUID string
     * @param region    the canonical region identifier (defaults to {@link #DEFAULT_REGION} when blank)
     * @return the endpoint path
     */
    public static String formatSkeClustersPath(final String projectId, final String region) {
        final String effectiveRegion = (region != null && !region.isBlank()) ? region.trim().toLowerCase() : DEFAULT_REGION;
        return String.format(SKE_CLUSTERS_PATH_TEMPLATE, projectId, effectiveRegion);
    }

    /**
     * Formats the relative endpoint path to fetch details for a single SKE cluster.
     *
     * @param projectId   the project UUID string
     * @param region      the canonical region identifier (defaults to {@link #DEFAULT_REGION} when blank)
     * @param clusterName the SKE cluster name
     * @return the endpoint path
     */
    public static String formatSkeClusterDetailPath(final String projectId, final String region, final String clusterName) {
        final String effectiveRegion = (region != null && !region.isBlank()) ? region.trim().toLowerCase() : DEFAULT_REGION;
        return String.format(SKE_CLUSTER_DETAIL_PATH_TEMPLATE, projectId, effectiveRegion, clusterName);
    }

    /**
     * Formats the full URL to list SKE clusters for a project and region.
     *
     * @param baseUrl   the SKE API base URL (or null for default)
     * @param projectId the project UUID string
     * @param region    the canonical region identifier
     * @return the full URL
     */
    public static String formatSkeClustersUrl(final String baseUrl, final String projectId, final String region) {
        final String base = (baseUrl != null && !baseUrl.isBlank()) ? baseUrl.replaceAll("/+$", "") : DEFAULT_SKE_API_URL;
        return base + formatSkeClustersPath(projectId, region);
    }

    /**
     * Formats the full URL to list SKE clusters using the default SKE API base URL.
     *
     * @param projectId the project UUID string
     * @param region    the canonical region identifier
     * @return the full URL
     */
    public static String formatSkeClustersUrl(final String projectId, final String region) {
        return formatSkeClustersUrl(DEFAULT_SKE_API_URL, projectId, region);
    }

    /**
     * Formats the full URL to fetch details for a single SKE cluster.
     *
     * @param baseUrl     the SKE API base URL (or null for default)
     * @param projectId   the project UUID string
     * @param region      the canonical region identifier
     * @param clusterName the SKE cluster name
     * @return the full URL
     */
    public static String formatSkeClusterDetailUrl(final String baseUrl,
                                                   final String projectId,
                                                   final String region,
                                                   final String clusterName) {
        final String base = (baseUrl != null && !baseUrl.isBlank()) ? baseUrl.replaceAll("/+$", "") : DEFAULT_SKE_API_URL;
        return base + formatSkeClusterDetailPath(projectId, region, clusterName);
    }

    /**
     * Formats the complete Cost API URL to fetch project costs for a given customer account ID and period.
     *
     * @param baseUrl           the cost API base URL
     * @param customerAccountId the customer account / organization UUID string
     * @param fromDate          inclusive start date (YYYY-MM-DD)
     * @param toDate            inclusive end date (YYYY-MM-DD)
     * @return the complete URL to query project costs
     */
    public static String formatCostsUrl(final String baseUrl, final String customerAccountId, final String fromDate, final String toDate) {
        final String base = (baseUrl != null && !baseUrl.isBlank()) ? baseUrl : DEFAULT_COST_API_URL;
        return String.format("%s/v3/costs/%s?from=%s&to=%s&granularity=daily&includeZeroCosts=true", base, customerAccountId, fromDate, toDate);
    }

    /**
     * Formats the Cost API URL using the default base URL.
     *
     * @param customerAccountId the customer account / organization UUID string
     * @param fromDate          inclusive start date (YYYY-MM-DD)
     * @param toDate            inclusive end date (YYYY-MM-DD)
     * @return the complete URL to query project costs
     */
    public static String formatCostsUrl(final String customerAccountId, final String fromDate, final String toDate) {
        return formatCostsUrl(DEFAULT_COST_API_URL, customerAccountId, fromDate, toDate);
    }

    /**
     * Checks if an error message explicitly indicates that a service is not enabled / disabled in a project or region.
     * Only explicit "Service not enabled" / "not enabled" phrasing (as returned with HTTP 403) counts here.
     * Bare or generic 404 "not found" messages do NOT count; structured HTTP 404 "project not found" payloads
     * returned by STACKIT Object Storage v2 and IaaS v2 are matched only by {@link #isServiceDisabled(Throwable)}
     * when accompanied by HTTP status 404.
     *
     * @param msg the error message
     * @return true if the message explicitly indicates a disabled/inactive service
     */
    public static boolean isServiceDisabled(final String msg) {
        if (msg == null || msg.isBlank()) {
            return false;
        }
        final String lower = msg.toLowerCase(Locale.ROOT);
        return lower.contains("service not enabled")
                || lower.contains("servicenotenabled")
                || lower.contains("not enabled");
    }

    /**
     * Checks if a Throwable indicates that a service is not enabled / disabled in a project or region.
     * Matches:
     * <ul>
     *   <li>Explicit HTTP 403 "Service not enabled" / "servicenotenabled" / "not enabled" responses.</li>
     *   <li>Explicit structured STACKIT HTTP 404 "project not enabled" SDK {@code ApiException} payloads:
     *       Object Storage v2 ({@code "project.not_found"}) and IaaS v2 ({@code "resource not found: project"}).</li>
     * </ul>
     * Bare/empty HTTP 404 responses and unrelated 404 payloads (e.g. {@code "not found"} or {@code "bucket not found"})
     * return {@code false} to avoid false positives.
     *
     * @param t the throwable
     * @return true if the throwable indicates a disabled/inactive service
     */
    public static boolean isServiceDisabled(final Throwable t) {
        if (t == null) {
            return false;
        }
        if (t instanceof cloud.stackit.sdk.core.exception.ApiException apiEx) {
            return isApiExceptionServiceDisabled(apiEx);
        }
        if (isServiceDisabled(t.getMessage())) {
            return true;
        }
        if (t.getCause() != null && t.getCause() != t) {
            return isServiceDisabled(t.getCause());
        }
        return false;
    }

    private static boolean isApiExceptionServiceDisabled(final cloud.stackit.sdk.core.exception.ApiException apiEx) {
        if (apiEx.getCode() == 404) {
            return isStructuredProjectNotFound(apiEx.getResponseBody())
                    || isStructuredProjectNotFound(apiEx.getMessage());
        }
        if (isServiceDisabled(apiEx.getResponseBody()) || isServiceDisabled(apiEx.getMessage())) {
            return true;
        }
        return apiEx.getCause() != null && apiEx.getCause() != apiEx && isServiceDisabled(apiEx.getCause());
    }

    private static boolean isStructuredProjectNotFound(final String payload) {
        if (payload == null || payload.isBlank()) {
            return false;
        }
        final String lower = payload.toLowerCase(Locale.ROOT);
        return lower.contains("project.not_found")
                || lower.contains("resource not found: project");
    }

    /**
     * Checks if an error message indicates an authorization, authentication, or permission failure.
     * Note: If the message indicates a disabled service (e.g. HTTP 403 with "Service not enabled"),
     * this returns false so disabled services are not misclassified as permission issues.
     *
     * @param msg the error message
     * @return true if the message indicates a permission issue
     */
    public static boolean isPermissionIssue(final String msg) {
        if (msg == null || msg.isBlank()) {
            return false;
        }
        if (isServiceDisabled(msg)) {
            return false;
        }
        final String lower = msg.toLowerCase();
        return lower.contains("403")
                || lower.contains("forbidden")
                || lower.contains("permission")
                || lower.contains("access denied")
                || lower.contains("accessdenied")
                || lower.contains("unauthorized")
                || lower.contains("401");
    }

    /**
     * Checks if a Throwable indicates an authorization or permission issue.
     *
     * @param t the throwable
     * @return true if indicates a permission issue
     */
    public static boolean isPermissionIssue(final Throwable t) {
        if (t == null) {
            return false;
        }
        if (isServiceDisabled(t)) {
            return false;
        }
        if (isPermissionIssue(t.getMessage())) {
            return true;
        }
        if (t.getCause() != null && t.getCause() != t) {
            return isPermissionIssue(t.getCause());
        }
        return false;
    }

    public static final int MAX_ERROR_MESSAGE_LENGTH = 500;

    /**
     * Sanitizes and extracts a concise error message from a raw error or SDK ApiException string,
     * removing multiline Istio headers, raw header payloads, redacting sensitive tokens, and truncating to a safe length.
     *
     * @param msg the raw error message
     * @return a sanitized, single-line error message
     */
    public static String cleanErrorMessage(final String msg) {
        if (msg == null || msg.isBlank()) {
            return "";
        }
        String cleaned = msg.trim();
        final int headersIdx = cleaned.indexOf("HTTP response headers:");
        if (headersIdx != -1) {
            cleaned = cleaned.substring(0, headersIdx).trim();
        }
        if (cleaned.startsWith("Message: ")) {
            final String[] lines = cleaned.split("\r?\n");
            final String firstLine = lines[0].substring("Message: ".length()).trim();
            String code = null;
            String body = null;
            for (final String line : lines) {
                final String trimmed = line.trim();
                if (trimmed.startsWith("HTTP response code: ")) {
                    code = trimmed.substring("HTTP response code: ".length()).trim();
                } else if (trimmed.startsWith("HTTP response body: ")) {
                    body = trimmed.substring("HTTP response body: ".length()).trim();
                }
            }
            if (body != null && !body.equals("null") && !body.isBlank()) {
                cleaned = (code != null && !code.equals("null") ? "HTTP " + code + ": " : "") + body;
            } else if (code != null && !code.equals("null")) {
                cleaned = "HTTP " + code + ": " + firstLine;
            } else {
                cleaned = firstLine;
            }
        }
        cleaned = cleaned.replaceAll("\\s+", " ").trim();
        // Redact bearer / auth tokens
        cleaned = cleaned.replaceAll("(?i)bearer\\s+[a-zA-Z0-9_\\-\\.]+", "Bearer [REDACTED]");
        // Redact password / secret / key in json or key-value format
        cleaned = cleaned.replaceAll("(?i)(\"?(?:password|token|secret|accessKey|secretAccessKey)\"?\\s*[:=]\\s*\")[^\"]*(\")", "$1[REDACTED]$2");
        if (cleaned.length() > MAX_ERROR_MESSAGE_LENGTH) {
            cleaned = cleaned.substring(0, MAX_ERROR_MESSAGE_LENGTH - 3) + "...";
        }
        return cleaned;
    }

    /**
     * Extracts a concise error message from a Throwable, handling STACKIT SDK ApiExceptions cleanly.
     *
     * @param t the throwable
     * @return a sanitized, concise error message
     */
    public static String cleanErrorMessage(final Throwable t) {
        if (t == null) {
            return "";
        }
        if (t instanceof cloud.stackit.sdk.core.exception.ApiException apiEx) {
            final int code = apiEx.getCode();
            final String body = apiEx.getResponseBody();
            if (body != null && !body.isBlank() && !"null".equalsIgnoreCase(body.trim())) {
                return cleanErrorMessage("HTTP " + code + ": " + body.trim());
            }
            if (code > 0) {
                final String cleaned = cleanErrorMessage(apiEx.getMessage());
                if (cleaned.startsWith("HTTP " + code)) {
                    return cleaned;
                }
                return "HTTP " + code + (!cleaned.isBlank() ? ": " + cleaned : "");
            }
        }
        return cleanErrorMessage(t.getMessage());
    }
}

