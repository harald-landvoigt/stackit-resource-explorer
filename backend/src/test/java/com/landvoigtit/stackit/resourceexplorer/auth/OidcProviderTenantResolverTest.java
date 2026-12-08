package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.oidc.OidcTenantConfig;
import io.quarkus.oidc.runtime.OidcTenantConfig.ApplicationType;
import io.quarkus.oidc.runtime.OidcTenantConfig.Authentication.CookieSameSite;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

public class OidcProviderTenantResolverTest {

    @Test
    public void testReturnsNullWhenDisabled() {
        final AuthConfig disabled = new AuthConfig(
                false, "generic", Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), "openid profile email", true, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, Optional.empty());
        final OidcProviderTenantResolver resolver = new OidcProviderTenantResolver(disabled);
        final OidcTenantConfig resolved = resolver.resolve(null, null).await().indefinitely();
        assertNull(resolved);
    }

    @Test
    public void testBuildsKeycloakConfig() {
        final AuthConfig config = new AuthConfig(
                true, "keycloak", Optional.empty(), Optional.of("https://sso.example.com/realms/main"),
                Optional.of("resource-explorer"), Optional.of("super-secret"),
                "openid profile email", true, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.of("0123456789abcdef0123456789abcdef"),
                true, Optional.empty());
        final OidcProviderTenantResolver resolver = new OidcProviderTenantResolver(config);
        final OidcTenantConfig tenant = resolver.resolve(null, null).await().indefinitely();

        assertNotNull(tenant);
        assertEquals(OidcProviderTenantResolver.TENANT_ID, tenant.tenantId().orElseThrow());
        assertTrue(tenant.tenantEnabled());
        assertEquals("https://sso.example.com/realms/main", tenant.authServerUrl().orElseThrow());
        assertEquals("resource-explorer", tenant.clientId().orElseThrow());
        assertEquals("super-secret", tenant.credentials().secret().orElseThrow());
        assertEquals(ApplicationType.HYBRID, tenant.applicationType().orElseThrow());
        assertEquals("/auth/callback", tenant.authentication().redirectPath().orElseThrow());
        assertTrue(tenant.authentication().restorePathAfterRedirect());
        assertTrue(tenant.authentication().pkceRequired().orElse(false));
        assertEquals(List.of("openid", "profile", "email"), tenant.authentication().scopes().orElseThrow());
        assertTrue(tenant.authentication().verifyAccessToken());
        assertEquals(CookieSameSite.LAX, tenant.authentication().cookieSameSite());
        assertTrue(tenant.authentication().cookieForceSecure());
        assertFalse(tenant.authentication().javaScriptAutoRedirect());
        assertTrue(tenant.tokenStateManager().splitTokens());
        assertEquals("0123456789abcdef0123456789abcdef", tenant.tokenStateManager().encryptionSecret().orElseThrow());
        assertEquals("post_logout_redirect_uri", tenant.logout().postLogoutUriParam());
        assertTrue(tenant.logout().extraParams().isEmpty());
    }

    @Test
    public void testBuildsEntraAndCognitoPresets() {
        final AuthConfig entraConfig = new AuthConfig(
                true, "entra", Optional.empty(), Optional.of("https://login.microsoftonline.com/tid/v2.0"),
                Optional.of("entra-client"), Optional.empty(),
                "openid profile email", true, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.of("0123456789abcdef0123456789abcdef"),
                false, Optional.empty());
        final OidcTenantConfig entraTenant = new OidcProviderTenantResolver(entraConfig).buildTenantConfig();
        assertFalse(entraTenant.authentication().verifyAccessToken());
        assertFalse(entraTenant.authentication().cookieForceSecure());
        assertTrue(entraTenant.credentials().secret().isEmpty());

        final AuthConfig cognitoConfig = new AuthConfig(
                true, "cognito", Optional.empty(), Optional.of("https://cognito-idp.eu-central-1.amazonaws.com/pool-1"),
                Optional.of("cognito-client"), Optional.of("cognito-secret"),
                "openid email", true, Optional.empty(),
                Optional.of("https://my-domain.auth.eu-central-1.amazoncognito.com/logout"),
                Optional.empty(), Optional.of("0123456789abcdef0123456789abcdef"),
                true, Optional.empty());
        final OidcTenantConfig cognitoTenant = new OidcProviderTenantResolver(cognitoConfig).buildTenantConfig();
        assertTrue(cognitoTenant.authentication().verifyAccessToken());
        assertEquals("https://my-domain.auth.eu-central-1.amazoncognito.com/logout",
                cognitoTenant.endSessionPath().orElseThrow());
        assertEquals("logout_uri", cognitoTenant.logout().postLogoutUriParam());
        assertEquals("cognito-client", cognitoTenant.logout().extraParams().get("client_id"));
    }
}
