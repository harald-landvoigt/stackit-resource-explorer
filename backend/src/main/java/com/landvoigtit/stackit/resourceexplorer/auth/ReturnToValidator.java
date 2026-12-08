package com.landvoigtit.stackit.resourceexplorer.auth;

import java.net.URI;

/**
 * Validates and sanitizes post-login redirect targets to prevent open-redirect vulnerabilities.
 */
public final class ReturnToValidator {

    public static final int MAX_LENGTH = 2048;

    private ReturnToValidator() {
        // Utility class
    }

    /**
     * Ensures the given redirect target is a safe same-origin relative path starting with a single {@code '/'}.
     *
     * @param rawReturnTo raw returnTo parameter from the login request
     * @return sanitized relative path, or {@code "/"} if missing or unsafe
     */
    public static String sanitize(final String rawReturnTo) {
        if (rawReturnTo == null || rawReturnTo.isBlank()) {
            return "/";
        }
        final String candidate = rawReturnTo.trim();
        if (candidate.length() > MAX_LENGTH || !candidate.startsWith("/") || candidate.startsWith("//")) {
            return "/";
        }
        if (hasUnsafeCharacters(candidate) || hasSchemePrefix(candidate)) {
            return "/";
        }
        try {
            final URI parsed = URI.create(candidate);
            if (parsed.getScheme() != null || parsed.getRawAuthority() != null || parsed.getHost() != null) {
                return "/";
            }
        } catch (final IllegalArgumentException e) {
            return "/";
        }
        return candidate;
    }

    private static boolean hasUnsafeCharacters(final String value) {
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            if (c == '\\' || Character.isISOControl(c)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasSchemePrefix(final String value) {
        final int queryIdx = value.indexOf('?');
        final int fragIdx = value.indexOf('#');
        final int cutoff = minPositiveIndex(value.length(), queryIdx, fragIdx);
        final String pathSegment = value.substring(0, cutoff);
        return pathSegment.contains("://") || pathSegment.contains(":");
    }

    private static int minPositiveIndex(final int length, final int a, final int b) {
        int result = length;
        if (a >= 0 && a < result) {
            result = a;
        }
        if (b >= 0 && b < result) {
            result = b;
        }
        return result;
    }
}
