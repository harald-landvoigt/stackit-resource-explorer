package com.landvoigtit.stackit.resourceexplorer.auth;

/**
 * Current authentication posture and user summary returned by {@code GET /auth/me}.
 */
public record AuthStatusDto(
        boolean authEnabled,
        boolean authenticated,
        String providerName,
        AuthUserDto user,
        Integer idleTimeoutSeconds
) {
}
