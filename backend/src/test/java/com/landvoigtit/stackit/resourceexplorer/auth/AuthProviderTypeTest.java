package com.landvoigtit.stackit.resourceexplorer.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class AuthProviderTypeTest {

    @Test
    public void testFromStringAliasesAndFallback() {
        assertEquals(AuthProviderType.GENERIC, AuthProviderType.fromString(null));
        assertEquals(AuthProviderType.GENERIC, AuthProviderType.fromString(" "));
        assertEquals(AuthProviderType.GENERIC, AuthProviderType.fromString("oidc"));
        assertEquals(AuthProviderType.GENERIC, AuthProviderType.fromString("sso"));
        assertEquals(AuthProviderType.KEYCLOAK, AuthProviderType.fromString("keycloak"));
        assertEquals(AuthProviderType.KEYCLOAK, AuthProviderType.fromString("KEYCLOAK"));
        assertEquals(AuthProviderType.ENTRA, AuthProviderType.fromString("entra"));
        assertEquals(AuthProviderType.ENTRA, AuthProviderType.fromString("entra-id"));
        assertEquals(AuthProviderType.ENTRA, AuthProviderType.fromString("azure"));
        assertEquals(AuthProviderType.ENTRA, AuthProviderType.fromString("azuread"));
        assertEquals(AuthProviderType.ENTRA, AuthProviderType.fromString("azure-ad"));
        assertEquals(AuthProviderType.COGNITO, AuthProviderType.fromString("cognito"));
        assertEquals(AuthProviderType.COGNITO, AuthProviderType.fromString("aws"));
        assertEquals(AuthProviderType.COGNITO, AuthProviderType.fromString("aws-cognito"));
        assertEquals(AuthProviderType.GENERIC, AuthProviderType.fromString("unknown-provider"));
    }

    @Test
    public void testProviderDefaults() {
        assertEquals("Single Sign-On", AuthProviderType.GENERIC.defaultDisplayName());
        assertTrue(AuthProviderType.GENERIC.defaultVerifyAccessToken());
        assertEquals("post_logout_redirect_uri", AuthProviderType.GENERIC.defaultPostLogoutUriParam());
        assertFalse(AuthProviderType.GENERIC.requiresClientIdOnLogout());

        assertEquals("Keycloak", AuthProviderType.KEYCLOAK.defaultDisplayName());
        assertTrue(AuthProviderType.KEYCLOAK.defaultVerifyAccessToken());
        assertFalse(AuthProviderType.KEYCLOAK.requiresClientIdOnLogout());

        assertEquals("Microsoft Entra ID", AuthProviderType.ENTRA.defaultDisplayName());
        assertFalse(AuthProviderType.ENTRA.defaultVerifyAccessToken());
        assertFalse(AuthProviderType.ENTRA.requiresClientIdOnLogout());

        assertEquals("AWS Cognito", AuthProviderType.COGNITO.defaultDisplayName());
        assertTrue(AuthProviderType.COGNITO.defaultVerifyAccessToken());
        assertEquals("logout_uri", AuthProviderType.COGNITO.defaultPostLogoutUriParam());
        assertTrue(AuthProviderType.COGNITO.requiresClientIdOnLogout());
    }
}
