package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.oidc.server.OidcWiremockTestResource;

import java.util.List;
import java.util.Map;

/**
 * Test profile enabling OIDC authentication backed by {@link OidcWiremockTestResource}.
 */
public class AuthEnabledTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "stackit.auth.enabled", "true",
                "stackit.auth.provider", "keycloak",
                "stackit.auth.issuer-url", "${keycloak.url}/realms/quarkus",
                "stackit.auth.client-id", "resource-explorer",
                "stackit.auth.session-secret", "0123456789abcdef0123456789abcdef"
        );
    }

    @Override
    public List<TestResourceEntry> testResources() {
        return List.of(new TestResourceEntry(OidcWiremockTestResource.class));
    }
}
