package com.aitravelplanner.integrations.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

/**
 * Chọn adapter AI theo {@code app.integration.ai.mode} (mock | real — ADR-E07).
 * real: Gemini qua Spring AI; thiếu {@code AI_API_KEY} ⇒ dừng khởi động, không âm thầm rơi về mock.
 * mock: xếp lịch tất định, không tạo client Gemini ({@link AiModelToggle}).
 */
@Configuration
public class AiConfig {

    private static final Logger log = LoggerFactory.getLogger(AiConfig.class);
    static final String PROMPT_PATH = "prompts/itinerary-generate.v3.md";
    static final String REAL = "real";

    static boolean isReal(String mode) {
        return REAL.equalsIgnoreCase(mode == null ? "" : mode.trim());
    }

    /**
     * Client Gemini có giới hạn thời gian chờ (autoconfig của Spring AI không đặt) — tránh một lần gọi treo giữ luồng
     * planner mãi. Có bean này thì autoconfig bỏ qua client của nó ({@code @ConditionalOnMissingBean}).
     */
    @Bean
    @ConditionalOnProperty(name = "app.experimental.gemini.mode", havingValue = REAL)
    public Client googleGenAiClient(@Value("${spring.ai.google.genai.api-key:}") String apiKey,
                                    @Value("${app.experimental.gemini.timeout:PT90S}") Duration timeout) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("app.experimental.gemini.mode=real requires AI_API_KEY");
        }
        return Client.builder()
                .apiKey(apiKey)
                .httpOptions(HttpOptions.builder().timeout((int) timeout.toMillis()).build())
                .build();
    }

    @Bean
    public ItineraryAiClient itineraryAiClient(
            @Value("${app.experimental.gemini.mode:mock}") String mode,
            @Value("${spring.ai.google.genai.chat.options.model:gemini-3.5-flash}") String model,
            ObjectProvider<ChatModel> chatModel,
            ObjectMapper objectMapper) {
        if (!isReal(mode)) {
            log.info("AI itinerary adapter: rule-based planner (no LLM) — set INTEGRATION_AI=real + AI_API_KEY for Gemini");
            return new DeterministicItineraryAiClient();
        }
        ChatModel gemini = chatModel.getIfAvailable();
        if (gemini == null) {
            throw new IllegalStateException("INTEGRATION_AI=real but no Gemini ChatModel was configured");
        }
        log.info("AI itinerary adapter: Gemini model={}", model);
        return new GeminiItineraryAiClient(gemini, model, loadPrompt(), objectMapper);
    }

    static String loadPrompt() {
        try (InputStream in = new ClassPathResource(PROMPT_PATH).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Missing prompt " + PROMPT_PATH, e);
        }
    }
}
