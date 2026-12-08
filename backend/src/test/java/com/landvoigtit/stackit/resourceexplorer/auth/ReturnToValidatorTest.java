package com.landvoigtit.stackit.resourceexplorer.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class ReturnToValidatorTest {

    @Test
    public void testAllowsSafeRelativePathsAndDeepLinks() {
        assertEquals("/", ReturnToValidator.sanitize("/"));
        assertEquals("/?q=ske&type=Kubernetes+Clusters&tab=access",
                ReturnToValidator.sanitize(" /?q=ske&type=Kubernetes+Clusters&tab=access "));
        assertEquals("/?q=https://example.org", ReturnToValidator.sanitize("/?q=https://example.org"));
        assertEquals("/?q=Token%20Flow", ReturnToValidator.sanitize("/?q=Token%20Flow"));
        assertEquals("/dashboard#section-1", ReturnToValidator.sanitize("/dashboard#section-1"));
    }

    @Test
    public void testRejectsMissingOrUnsafeRedirects() {
        assertEquals("/", ReturnToValidator.sanitize(null));
        assertEquals("/", ReturnToValidator.sanitize(""));
        assertEquals("/", ReturnToValidator.sanitize("   "));
        assertEquals("/", ReturnToValidator.sanitize("https://evil.example.com"));
        assertEquals("/", ReturnToValidator.sanitize("http://evil.example.com/path"));
        assertEquals("/", ReturnToValidator.sanitize("//evil.example.com"));
        assertEquals("/", ReturnToValidator.sanitize("/\\evil.example.com"));
        assertEquals("/", ReturnToValidator.sanitize("/foo\r\nLocation: https://evil.example.com"));
        assertEquals("/", ReturnToValidator.sanitize("/javascript:alert(1)"));
        assertEquals("/", ReturnToValidator.sanitize("/foo bar"));
        assertEquals("/", ReturnToValidator.sanitize("/path{bad}"));
        assertEquals("/", ReturnToValidator.sanitize("relative-without-slash"));
        assertEquals("/", ReturnToValidator.sanitize("/" + "a".repeat(ReturnToValidator.MAX_LENGTH)));
    }
}
