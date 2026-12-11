package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.oidc.SecurityEvent;
import io.quarkus.oidc.common.OidcEndpoint;
import io.quarkus.oidc.common.OidcRequestContextProperties;
import io.quarkus.oidc.common.OidcRequestFilter;
import io.quarkus.oidc.common.OidcResponseFilter;
import io.quarkus.security.identity.SecurityIdentity;
import io.smallrye.mutiny.Uni;
import io.vertx.core.http.HttpMethod;
import io.vertx.mutiny.core.buffer.Buffer;
import io.vertx.mutiny.ext.web.client.HttpRequest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import lombok.extern.slf4j.Slf4j;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Logs Quarkus OIDC back-channel HTTP communication with the Identity Provider
 * (discovery, JWKS, token exchange, token refresh, etc.) and OIDC session lifecycle events
 * without exposing secrets, authorization codes, or raw JWTs.
 */
@ApplicationScoped
@OidcEndpoint(OidcEndpoint.Type.ALL)
@Slf4j
public class OidcCommunicationLogger implements OidcRequestFilter, OidcResponseFilter {

    static final String PROP_START_NANOS = "stackit.oidc.log.startNanos";
    static final String PROP_METHOD = "stackit.oidc.log.method";
    static final String PROP_TARGET = "stackit.oidc.log.target";
    static final String PROP_GRANT_TYPE = "stackit.oidc.log.grantType";

    @Override
    public Uni<Void> filter(final OidcRequestFilterContext requestContext) {
        if (requestContext == null) {
            return Uni.createFrom().voidItem();
        }
        final HttpRequest<Buffer> request = requestContext.request();
        final String method = resolveMethod(request);
        final String target = resolveSanitizedTarget(request);
        final String grantType = extractSafeGrantType(requestContext.requestBody());

        final OidcRequestContextProperties props = requestContext.contextProperties();
        if (props != null) {
            props.put(PROP_START_NANOS, System.nanoTime());
            props.put(PROP_METHOD, method);
            props.put(PROP_TARGET, target);
            if (grantType != null) {
                props.put(PROP_GRANT_TYPE, grantType);
            }
        }

        if (grantType != null) {
            log.info("OIDC IdP request: method={} url={} grantType={}", method, target, grantType);
        } else {
            log.info("OIDC IdP request: method={} url={}", method, target);
        }
        return Uni.createFrom().voidItem();
    }

    @Override
    public Uni<Void> filter(final OidcResponseFilterContext responseContext) {
        if (responseContext == null) {
            return Uni.createFrom().voidItem();
        }
        final OidcRequestContextProperties props = responseContext.requestProperties();
        final String method = props != null ? props.getString(PROP_METHOD) : null;
        final String target = props != null ? props.getString(PROP_TARGET) : null;
        final String grantType = props != null ? props.getString(PROP_GRANT_TYPE) : null;
        final Long startNanos = props != null ? props.get(PROP_START_NANOS, Long.class) : null;
        final long durationMs = startNanos != null
                ? TimeUnit.NANOSECONDS.toMillis(Math.max(0L, System.nanoTime() - startNanos))
                : -1L;

        final int status = responseContext.statusCode();
        final String safeMethod = method != null ? method : "UNKNOWN";
        final String safeTarget = target != null ? target : "unknown";

        if (status >= 400) {
            if (grantType != null) {
                log.warn("OIDC IdP response: method={} url={} grantType={} status={} durationMs={}",
                        safeMethod, safeTarget, grantType, status, durationMs);
            } else {
                log.warn("OIDC IdP response: method={} url={} status={} durationMs={}",
                        safeMethod, safeTarget, status, durationMs);
            }
        } else {
            if (grantType != null) {
                log.info("OIDC IdP response: method={} url={} grantType={} status={} durationMs={}",
                        safeMethod, safeTarget, grantType, status, durationMs);
            } else {
                log.info("OIDC IdP response: method={} url={} status={} durationMs={}",
                        safeMethod, safeTarget, status, durationMs);
            }
        }
        return Uni.createFrom().voidItem();
    }

    /**
     * Observes Quarkus OIDC lifecycle events (login, session refresh, logout, server availability).
     *
     * @param event the OIDC security event
     */
    public void onSecurityEvent(@Observes final SecurityEvent event) {
        if (event == null || event.getEventType() == null) {
            return;
        }
        final SecurityEvent.Type type = event.getEventType();
        final String principal = resolvePrincipal(event.getSecurityIdentity());
        final Object authServerUrl = event.getEventProperties() != null
                ? event.getEventProperties().get(SecurityEvent.AUTH_SERVER_URL)
                : null;

        switch (type) {
            case OIDC_SERVER_NOT_AVAILABLE ->
                    log.warn("OIDC event: type={} authServerUrl={}", type, authServerUrl);
            case OIDC_LOGOUT_RP_INITIATED_SESSION_EXPIRED ->
                    log.warn("OIDC event: type={} principal={}", type, principal);
            case OIDC_SERVER_AVAILABLE ->
                    log.info("OIDC event: type={} authServerUrl={}", type, authServerUrl);
            default ->
                    log.info("OIDC event: type={} principal={}", type, principal);
        }
    }

    static String resolveMethod(final HttpRequest<Buffer> request) {
        if (request == null) {
            return "UNKNOWN";
        }
        final HttpMethod method = request.method();
        return method != null ? method.name() : "UNKNOWN";
    }

    static String resolveSanitizedTarget(final HttpRequest<Buffer> request) {
        if (request == null) {
            return "unknown";
        }
        final String rawUri = request.uri();
        final String sanitizedPath = stripQueryAndFragment(rawUri);
        if (sanitizedPath.startsWith("http://") || sanitizedPath.startsWith("https://")) {
            return sanitizedPath;
        }
        final String host = request.host();
        if (host == null || host.isBlank()) {
            return sanitizedPath.isEmpty() ? "unknown" : sanitizedPath;
        }
        final boolean ssl = Boolean.TRUE.equals(request.ssl());
        final String scheme = ssl ? "https" : "http";
        final int port = request.port();
        final boolean omitPort = port <= 0 || (ssl && port == 443) || (!ssl && port == 80);
        final String authority = omitPort ? host : host + ":" + port;
        return scheme + "://" + authority + sanitizedPath;
    }

    static String stripQueryAndFragment(final String uri) {
        if (uri == null || uri.isBlank()) {
            return "";
        }
        int cut = uri.length();
        final int queryIdx = uri.indexOf('?');
        if (queryIdx >= 0 && queryIdx < cut) {
            cut = queryIdx;
        }
        final int fragmentIdx = uri.indexOf('#');
        if (fragmentIdx >= 0 && fragmentIdx < cut) {
            cut = fragmentIdx;
        }
        return uri.substring(0, cut);
    }

    /**
     * Extracts only the {@code grant_type} parameter from a form-urlencoded OIDC token request body.
     * Never inspects or returns secrets, authorization codes, or refresh tokens.
     */
    static String extractSafeGrantType(final Buffer requestBody) {
        if (requestBody == null || requestBody.length() == 0) {
            return null;
        }
        final String body = requestBody.toString(StandardCharsets.UTF_8);
        for (final String pair : body.split("&")) {
            final int eq = pair.indexOf('=');
            if (eq > 0 && "grant_type".equals(pair.substring(0, eq))) {
                final String rawValue = pair.substring(eq + 1).trim();
                if (rawValue.isEmpty()) {
                    return null;
                }
                try {
                    return URLDecoder.decode(rawValue, StandardCharsets.UTF_8);
                } catch (final IllegalArgumentException e) {
                    return rawValue;
                }
            }
        }
        return null;
    }

    private static String resolvePrincipal(final SecurityIdentity identity) {
        if (identity == null || identity.isAnonymous() || identity.getPrincipal() == null) {
            return "anonymous";
        }
        final String name = identity.getPrincipal().getName();
        return (name != null && !name.isBlank()) ? name : "authenticated";
    }
}
