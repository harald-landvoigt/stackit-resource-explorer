package com.landvoigtit.stackit.resourceexplorer.auth;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.UriInfo;

import java.net.URI;

/**
 * Resolves the externally reachable base URL ({@code scheme://host[:port]}) of this service.
 * An explicit {@code stackit.auth.public-url} always wins; otherwise the reverse-proxy headers
 * {@code X-Forwarded-Proto} / {@code X-Forwarded-Host} (then {@code Host} / request base URI) are used.
 */
@ApplicationScoped
public class ExternalBaseUrlResolver {

    private final AuthConfig authConfig;

    @Inject
    public ExternalBaseUrlResolver(final AuthConfig authConfig) {
        this.authConfig = authConfig;
    }

    /**
     * Resolves the public base URL for the current request.
     *
     * @param uriInfo current request URI info (may be {@code null})
     * @param headers current request headers (may be {@code null})
     * @return public base URL without trailing slash
     */
    public String resolve(final UriInfo uriInfo, final MultivaluedMap<String, String> headers) {
        final String explicit = authConfig != null ? authConfig.getPublicUrl().orElse(null) : null;
        if (explicit != null) {
            return explicit;
        }
        final URI baseUri = uriInfo != null ? uriInfo.getBaseUri() : null;
        final String scheme = firstNonBlank(
                firstHeaderValue(headers, "X-Forwarded-Proto"),
                baseUri != null ? baseUri.getScheme() : null,
                "http");
        final String host = firstNonBlank(
                firstHeaderValue(headers, "X-Forwarded-Host"),
                firstHeaderValue(headers, HttpHeaders.HOST),
                baseUri != null ? baseUri.getAuthority() : null,
                "localhost");
        return scheme + "://" + host;
    }

    private static String firstHeaderValue(final MultivaluedMap<String, String> headers, final String name) {
        if (headers == null || name == null) {
            return null;
        }
        final String value = headers.getFirst(name);
        if (value == null || value.isBlank()) {
            return null;
        }
        final int commaIdx = value.indexOf(',');
        final String first = commaIdx >= 0 ? value.substring(0, commaIdx) : value;
        final String trimmed = first.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String firstNonBlank(final String... candidates) {
        if (candidates == null) {
            return null;
        }
        for (final String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate.trim();
            }
        }
        return null;
    }
}
