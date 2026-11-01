package com.aitravelplanner.integrations.identity;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code app.integration.identity.mode}: {@code mock} | {@code real} (ADR-E07, biến {@code INTEGRATION_IDENTITY}).
 * {@code app.integration.firebase.*}: file khoá service account và project id (emulator dùng {@code demo-travel}).
 */
@ConfigurationProperties(prefix = "app.integration")
public record IdentityProperties(@DefaultValue Identity identity, @DefaultValue Firebase firebase) {

    public enum Mode { MOCK, REAL }

    public record Identity(@DefaultValue("mock") Mode mode) {
    }

    public record Firebase(String configPath, @DefaultValue("demo-travel") String projectId) {
    }
}
