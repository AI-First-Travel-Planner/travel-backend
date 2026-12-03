package com.aitravelplanner.integrations.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Một công tắc cho AI: {@code app.integration.ai.mode} ({@code INTEGRATION_AI}). Khác {@code real} ⇒ loại các
 * autoconfig Gemini của Spring AI, vì chúng dừng khởi động khi thiếu khoá — mock, test, CI không cần khoá (ADR-E07).
 * Chạy sau khi {@code application.yaml} và {@code .env} đã nạp. Giữ nguyên các mục exclude có sẵn.
 */
public class AiModelToggle implements EnvironmentPostProcessor, Ordered {

    static final String MODE_PROPERTY = "app.experimental.gemini.mode";
    static final String EXCLUDE_PROPERTY = "spring.autoconfigure.exclude";
    static final List<String> GEMINI_AUTOCONFIGURATIONS = List.of(
            "org.springframework.ai.model.google.genai.autoconfigure.chat.GoogleGenAiChatAutoConfiguration",
            "org.springframework.ai.model.google.genai.autoconfigure.embedding.GoogleGenAiEmbeddingConnectionAutoConfiguration",
            "org.springframework.ai.model.google.genai.autoconfigure.embedding.GoogleGenAiTextEmbeddingAutoConfiguration");

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (AiConfig.isReal(environment.getProperty(MODE_PROPERTY))) {
            return;
        }
        List<String> excludes = new ArrayList<>(Binder.get(environment)
                .bind(EXCLUDE_PROPERTY, Bindable.listOf(String.class))
                .orElse(List.of()));
        GEMINI_AUTOCONFIGURATIONS.stream().filter(c -> !excludes.contains(c)).forEach(excludes::add);
        environment.getPropertySources().addFirst(new MapPropertySource("aiModelToggle",
                Map.of(EXCLUDE_PROPERTY, String.join(",", excludes))));
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
