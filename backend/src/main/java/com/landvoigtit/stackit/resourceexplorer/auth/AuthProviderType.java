package com.landvoigtit.stackit.resourceexplorer.auth;

import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Locale;

/**
 * Supported OIDC identity provider presets encapsulating provider-specific defaults.
 */
@Slf4j
public enum AuthProviderType {

    GENERIC("Single Sign-On", true, "post_logout_redirect_uri", false,
            List.of("name", "preferred_username", "email", "sub")),
    KEYCLOAK("Keycloak", true, "post_logout_redirect_uri", false,
            List.of("name", "preferred_username", "email", "sub")),
    ENTRA("Microsoft Entra ID", false, "post_logout_redirect_uri", false,
            List.of("name", "preferred_username", "upn", "email", "sub")),
    COGNITO("AWS Cognito", true, "logout_uri", true,
            List.of("name", "email", "cognito:username", "sub"));

    private final String defaultDisplayName;
    private final boolean defaultVerifyAccessToken;
    private final String defaultPostLogoutUriParam;
    private final boolean requiresClientIdOnLogout;
    private final List<String> displayNameClaimOrder;

    AuthProviderType(final String defaultDisplayName,
                     final boolean defaultVerifyAccessToken,
                     final String defaultPostLogoutUriParam,
                     final boolean requiresClientIdOnLogout,
                     final List<String> displayNameClaimOrder) {
        this.defaultDisplayName = defaultDisplayName;
        this.defaultVerifyAccessToken = defaultVerifyAccessToken;
        this.defaultPostLogoutUriParam = defaultPostLogoutUriParam;
        this.requiresClientIdOnLogout = requiresClientIdOnLogout;
        this.displayNameClaimOrder = displayNameClaimOrder;
    }

    public String defaultDisplayName() {
        return defaultDisplayName;
    }

    public boolean defaultVerifyAccessToken() {
        return defaultVerifyAccessToken;
    }

    public String defaultPostLogoutUriParam() {
        return defaultPostLogoutUriParam;
    }

    public boolean requiresClientIdOnLogout() {
        return requiresClientIdOnLogout;
    }

    public List<String> displayNameClaimOrder() {
        return displayNameClaimOrder;
    }

    /**
     * Parses a configured provider string into an {@link AuthProviderType}, falling back to {@link #GENERIC}.
     *
     * @param raw configured provider identifier or alias
     * @return matched {@link AuthProviderType}
     */
    public static AuthProviderType fromString(final String raw) {
        if (raw == null || raw.isBlank()) {
            return GENERIC;
        }
        final String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "generic", "oidc", "sso" -> GENERIC;
            case "keycloak" -> KEYCLOAK;
            case "entra", "entra-id", "azure", "azuread", "azure-ad" -> ENTRA;
            case "cognito", "aws", "aws-cognito" -> COGNITO;
            default -> {
                log.warn("Unknown stackit.auth.provider '{}'; falling back to 'generic'.", raw);
                yield GENERIC;
            }
        };
    }
}
