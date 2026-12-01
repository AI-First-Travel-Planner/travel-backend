package com.aitravelplanner.integrations.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.util.Locale;

/**
 * Chọn bản thật/mock của {@link PlannerModel} theo {@code app.integration.ai.mode} ({@code INTEGRATION_AI}, ADR-E07).
 * Bản thật chưa có — chờ ADR-E03. Prod không chạy mock (AC-AI-01.2).
 */
@Configuration
public class AiIntegrationConfig {

    private static final Logger log = LoggerFactory.getLogger(AiIntegrationConfig.class);

    @Bean
    public PlannerModel plannerModel(@Value("${app.integration.ai.mode:mock}") String mode, Environment environment) {
        switch (mode.trim().toLowerCase(Locale.ROOT)) {
            case "mock" -> {
                if (environment.acceptsProfiles(Profiles.of("prod"))) {
                    throw new IllegalStateException("INTEGRATION_AI=mock is not allowed with profile 'prod' (AC-AI-01.2)");
                }
                log.warn("Planner AI: MOCK (deterministic scenarios). Never use in prod.");
                return new MockPlannerModel();
            }
            case "real" -> throw new IllegalStateException(
                    "INTEGRATION_AI=real: no real AI provider yet - waiting for ADR-E03");
            default -> throw new IllegalStateException("INTEGRATION_AI must be 'mock' or 'real'");
        }
    }
}
