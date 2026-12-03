package com.aitravelplanner.integrations.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/** Một công tắc INTEGRATION_AI: khác real ⇒ autoconfig Gemini bị loại (không cần khoá); real ⇒ để nguyên. */
class AiModelToggleTest {

    private static StandardEnvironment env(Map<String, Object> properties) {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("test", properties));
        new AiModelToggle().postProcessEnvironment(env, null);
        return env;
    }

    @Test
    void mockOrMissingMode_excludesGeminiAutoconfig() {
        for (Map<String, Object> props : java.util.List.<Map<String, Object>>of(
                Map.of(AiModelToggle.MODE_PROPERTY, "mock"), Map.of())) {
            String exclude = env(props).getProperty("spring.autoconfigure.exclude");
            assertThat(exclude).contains(AiModelToggle.GEMINI_AUTOCONFIGURATIONS);
        }
    }

    @Test
    void existingExcludes_areKept() {
        String exclude = env(Map.of(AiModelToggle.MODE_PROPERTY, "mock",
                "spring.autoconfigure.exclude[0]", "com.example.Foo")).getProperty("spring.autoconfigure.exclude");
        assertThat(exclude).startsWith("com.example.Foo,").contains(AiModelToggle.GEMINI_AUTOCONFIGURATIONS);
    }

    @Test
    void realMode_leavesAutoconfigOn() {
        assertThat(env(Map.of(AiModelToggle.MODE_PROPERTY, "real")).getProperty("spring.autoconfigure.exclude"))
                .isNull();
        assertThat(env(Map.of(AiModelToggle.MODE_PROPERTY, " REAL ")).getProperty("spring.autoconfigure.exclude"))
                .isNull();
    }
}
