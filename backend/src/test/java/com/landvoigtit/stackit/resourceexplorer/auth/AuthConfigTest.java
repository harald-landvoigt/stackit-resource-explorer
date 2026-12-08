package com.landvoigtit.stackit.resourceexplorer.auth;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

public class AuthConfigTest {

    @Test
    public void testDisabledModeSkipsValidation() {
        final AuthConfig config = new AuthConfig(
                false, "generic", Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), "openid profile email", true, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, Optional.empty());
        assertDoesNotThrow(config::validateOnStartup);
        assertFalse(config.isEnabled());
    }

    @Test
    public void testEnabledRequiresIssuerAndClientId() {
        final AuthConfig missingIssuer = new AuthConfig(
                true, "keycloak", Optional.empty(), Optional.empty(), Optional.of("client-1"),
                Optional.empty(), "openid", true, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, Optional.empty());
        final IllegalStateException issuerEx = assertThrows(IllegalStateException.class, missingIssuer::validateOnStartup);
        assertTrue(issuerEx.getMessage().contains("issuer-url"));

        final AuthConfig missingClientId = new AuthConfig(
                true, "keycloak", Optional.empty(), Optional.of("https://idp.example.com/realms/main"),
                Optional.empty(), Optional.empty(), "openid", true, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, Optional.empty());
        final IllegalStateException clientEx = assertThrows(IllegalStateException.class, missingClientId::validateOnStartup);
        assertTrue(clientEx.getMessage().contains("client-id"));
    }

    @Test
    public void testSessionSecretAndScopeParsingAndPresets() {
        final AuthConfig config = new AuthConfig(
                true, "entra", Optional.empty(), Optional.of("https://login.microsoftonline.com/tenant/v2.0/"),
                Optional.of("my-client-id"), Optional.empty(), "profile, email", true, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.of("too-short"), true,
                Optional.of("https://explorer.example.com/"));

        assertDoesNotThrow(config::validateOnStartup);
        assertEquals("https://login.microsoftonline.com/tenant/v2.0", config.getIssuerUrl().orElseThrow());
        assertEquals("https://explorer.example.com", config.getPublicUrl().orElseThrow());
        assertEquals("Microsoft Entra ID", config.getEffectiveProviderName());
        assertFalse(config.isEffectiveVerifyAccessToken());
        assertEquals(List.of("openid", "profile", "email"), config.getParsedScopes());

        final String generated1 = config.getEffectiveSessionSecret();
        final String generated2 = config.getEffectiveSessionSecret();
        assertNotNull(generated1);
        assertTrue(generated1.length() >= AuthConfig.MIN_SESSION_SECRET_LENGTH);
        assertEquals(generated1, generated2);

        final String validSecret = "0123456789abcdef0123456789abcdef";
        final AuthConfig explicitSecretConfig = new AuthConfig(
                true, "cognito", Optional.of("Corp SSO"), Optional.of("https://cognito-idp.eu-central-1.amazonaws.com/pool"),
                Optional.of("cid"), Optional.of("csecret"), "openid email", true, Optional.of("false"),
                Optional.of("https://auth.example.com/logout"), Optional.empty(),
                Optional.of(validSecret), false, Optional.empty());
        assertEquals(validSecret, explicitSecretConfig.getEffectiveSessionSecret());
        assertEquals("Corp SSO", explicitSecretConfig.getEffectiveProviderName());
        assertFalse(explicitSecretConfig.isEffectiveVerifyAccessToken());
        assertEquals("logout_uri", explicitSecretConfig.getEffectivePostLogoutUriParam());

        final AuthConfig blankVerifyConfig = new AuthConfig(
                true, "cognito", Optional.empty(), Optional.of("https://cognito-idp.eu-central-1.amazonaws.com/pool"),
                Optional.of("cid"), Optional.empty(), "openid", true, Optional.of("   "),
                Optional.empty(), Optional.empty(), Optional.of(validSecret), false, Optional.empty());
        assertTrue(blankVerifyConfig.isEffectiveVerifyAccessToken());
    }
}
