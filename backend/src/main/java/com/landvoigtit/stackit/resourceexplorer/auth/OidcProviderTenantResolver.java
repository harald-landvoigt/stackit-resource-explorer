package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.oidc.OidcRequestContext;
import io.quarkus.oidc.OidcTenantConfig;
import io.quarkus.oidc.OidcTenantConfigBuilder;
import io.quarkus.oidc.TenantConfigResolver;
import io.quarkus.oidc.runtime.OidcTenantConfig.ApplicationType;
import io.quarkus.oidc.runtime.OidcTenantConfig.Authentication.CookieSameSite;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.time.Duration;

/**
 * Dynamically provides the active OIDC tenant configuration when authentication is enabled,
 * returning {@code null} when disabled so startup requires no external IdP.
 */
@ApplicationScoped
public class OidcProviderTenantResolver implements TenantConfigResolver {

    public static final String TENANT_ID = "stackit-oidc";
    public static final String CALLBACK_PATH = "/auth/callback";

    private final AuthConfig authConfig;
    private volatile OidcTenantConfig cachedConfig;

    @Inject
    public OidcProviderTenantResolver(final AuthConfig authConfig) {
        this.authConfig = authConfig;
    }

    @Override
    public Uni<OidcTenantConfig> resolve(final RoutingContext context,
                                         final OidcRequestContext<OidcTenantConfig> requestContext) {
        if (authConfig == null || !authConfig.isEnabled()) {
            return Uni.createFrom().nullItem();
        }
        return Uni.createFrom().item(getOrBuildConfig());
    }

    private OidcTenantConfig getOrBuildConfig() {
        OidcTenantConfig config = cachedConfig;
        if (config == null) {
            synchronized (this) {
                config = cachedConfig;
                if (config == null) {
                    config = buildTenantConfig();
                    cachedConfig = config;
                }
            }
        }
        return config;
    }

    OidcTenantConfig buildTenantConfig() {
        final String issuerUrl = authConfig.getIssuerUrl()
                .orElseThrow(() -> new IllegalStateException("stackit.auth.issuer-url must be configured"));
        final String clientId = authConfig.getClientId()
                .orElseThrow(() -> new IllegalStateException("stackit.auth.client-id must be configured"));
        final AuthProviderType providerType = authConfig.getProviderType();

        final OidcTenantConfigBuilder builder = OidcTenantConfig.builder()
                .tenantId(TENANT_ID)
                .tenantEnabled(true)
                .authServerUrl(issuerUrl)
                .clientId(clientId)
                .applicationType(ApplicationType.HYBRID);

        authConfig.getClientSecret().ifPresent(builder::credentials);
        authConfig.getEndSessionUrl().ifPresent(builder::endSessionPath);

        configureAuthentication(builder);
        configureToken(builder);
        configureTokenStateManager(builder);
        configureLogout(builder, providerType, clientId);

        return builder.build();
    }

    private void configureAuthentication(final OidcTenantConfigBuilder builder) {
        builder.authentication()
                .redirectPath(CALLBACK_PATH)
                .restorePathAfterRedirect(true)
                .pkceRequired(authConfig.isPkceRequired())
                .scopes(authConfig.getParsedScopes())
                .verifyAccessToken(authConfig.isEffectiveVerifyAccessToken())
                .cookieSameSite(CookieSameSite.LAX)
                .cookieForceSecure(authConfig.isCookieSecure())
                .javaScriptAutoRedirect(false)
                .end();
    }

    private void configureToken(final OidcTenantConfigBuilder builder) {
        builder.token()
                .refreshExpired(true)
                .refreshTokenTimeSkew(Duration.ofSeconds(30))
                .end();
    }

    private void configureTokenStateManager(final OidcTenantConfigBuilder builder) {
        builder.tokenStateManager()
                .splitTokens(true)
                .encryptionSecret(authConfig.getEffectiveSessionSecret())
                .end();
    }

    private void configureLogout(final OidcTenantConfigBuilder builder,
                                 final AuthProviderType providerType,
                                 final String clientId) {
        final var logoutBuilder = builder.logout()
                .postLogoutPath("/")
                .postLogoutUriParam(authConfig.getEffectivePostLogoutUriParam());
        if (providerType.requiresClientIdOnLogout()) {
            logoutBuilder.extraParam("client_id", clientId);
        }
        logoutBuilder.end();
    }
}
