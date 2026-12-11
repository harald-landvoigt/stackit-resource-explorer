package com.landvoigtit.stackit.resourceexplorer.auth;

/**
 * Authenticated user profile summary returned to the frontend by {@code GET /auth/me}.
 */
public record AuthUserDto(
        String subject,
        String displayName,
        String email
) {
}
