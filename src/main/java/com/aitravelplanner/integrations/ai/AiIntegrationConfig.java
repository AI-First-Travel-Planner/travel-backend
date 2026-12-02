package com.aitravelplanner.integrations.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Locale;

/**
 * Chọn bản thật/mock của {@link PlannerModel} theo {@code app.integration.ai.mode} ({@code INTEGRATION_AI}, ADR-E07).
 * Bản thật: Gemini (ADR-E03). Prod không chạy mock (AC-AI-01.2).
 */
@Configuration
public class AiIntegrationConfig {

    private static final Logger log = LoggerFactory.getLogger(AiIntegrationConfig.class);

    /** Một lần gọi AI (OQ-22, Bình chốt 01/12/2026); hai lần vẫn dưới 55 giây của job. */
    private static final Duration CALL_TIMEOUT = Duration.ofSeconds(25);
    private static final String GEMINI_BASE_URL = "https://generativelanguage.googleapis.com";

    @Bean
    public PlannerModel plannerModel(@Value("${app.integration.ai.mode:mock}") String mode,
                                     @Value("${app.integration.ai.gemini.api-key:}") String geminiApiKey,
                                     @Value("${app.integration.ai.gemini.model:}") String geminiModel,
                                     Environment environment) {
        switch (mode.trim().toLowerCase(Locale.ROOT)) {
            case "mock" -> {
                if (environment.acceptsProfiles(Profiles.of("prod"))) {
                    throw new IllegalStateException("INTEGRATION_AI=mock is not allowed with profile 'prod' (AC-AI-01.2)");
                }
                log.warn("Planner AI: MOCK (deterministic scenarios). Never use in prod.");
                return new MockPlannerModel();
            }
            case "real" -> {
                return gemini(geminiApiKey.trim(), geminiModel.trim());
            }
            default -> throw new IllegalStateException("INTEGRATION_AI must be 'mock' or 'real'");
        }
    }

    private static PlannerModel gemini(String apiKey, String model) {
        if (apiKey.isEmpty()) {
            throw new IllegalStateException("INTEGRATION_AI=real requires GEMINI_API_KEY (ADR-E03)");
        }
        if (model.isEmpty() || model.endsWith("latest")) {
            throw new IllegalStateException(
                    "app.integration.ai.gemini.model must be a pinned model id, not a 'latest' alias (AC-AI-01.3)");
        }
        log.info("Planner AI: Gemini model={}", model);
        return new GeminiPlannerModel(httpClient(GEMINI_BASE_URL, CALL_TIMEOUT), model, apiKey);
    }

    static RestClient.Builder httpClient(String baseUrl, Duration timeout) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(timeout);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory);
    }
}
