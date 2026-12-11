package com.landvoigtit.stackit.resourceexplorer.auth;

/**
 * Response returned by {@code POST /auth/logout} directing the browser to complete logout.
 */
public record LogoutResponseDto(
        String logoutUrl
) {
}
