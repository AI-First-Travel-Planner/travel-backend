package com.aitravelplanner.integrations.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.genai.errors.ApiException;
import com.google.genai.errors.GenAiIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;

/**
 * Bản thật: Gemini qua Spring AI ({@code GoogleGenAiChatModel}). Đầu ra bị ép JSON theo schema của
 * {@link AiPlanSet}; planner vẫn parse + kiểm từng phương án bằng bộ kiểm tất định (rule 07).
 * Không log prompt, body request/response hay dữ liệu chuyến (rule 04) — chỉ mã/trạng thái lỗi.
 */
public class GeminiItineraryAiClient implements ItineraryAiClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiItineraryAiClient.class);
    static final String JSON = "application/json";
    private static final int MAX_ERROR_LENGTH = 200;

    private final ChatModel chatModel;
    private final ObjectMapper objectMapper;
    private final String model;
    private final String systemPrompt;
    private final String responseSchema;

    public GeminiItineraryAiClient(ChatModel chatModel, String model, String systemPrompt, ObjectMapper objectMapper) {
        this.chatModel = chatModel;
        this.objectMapper = objectMapper;
        this.model = model;
        this.systemPrompt = systemPrompt;
        try {
            this.responseSchema = objectMapper.writeValueAsString(outputSchema());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public String modelName() {
        return model;
    }

    @Override
    public AiPlanSet propose(AiPlanRequest request) {
        GoogleGenAiChatOptions options = GoogleGenAiChatOptions.builder()
                .model(model)
                .responseMimeType(JSON)
                .responseSchema(responseSchema)
                .build();
        Prompt prompt = new Prompt(List.of(new SystemMessage(systemPrompt), new UserMessage(toJson(request))), options);

        ChatResponse response;
        try {
            response = chatModel.call(prompt);
        } catch (RuntimeException e) {
            throw translate(e);
        }
        if (response == null || response.getResults() == null || response.getResults().isEmpty()) {
            throw new AiClientException("AI_EMPTY_RESPONSE", true);
        }

        Generation first = response.getResults().get(0);
        String finishReason = first.getMetadata() == null || first.getMetadata().getFinishReason() == null ? ""
                : first.getMetadata().getFinishReason().toUpperCase(Locale.ROOT);
        if (finishReason.contains("SAFETY") || finishReason.contains("BLOCKLIST")
                || finishReason.contains("PROHIBITED")) {
            throw new AiClientException("AI_REFUSAL " + finishReason, false);
        }
        if (finishReason.contains("MAX_TOKENS")) {
            throw new AiClientException("AI_OUTPUT_TRUNCATED", true);
        }

        // Mỗi part của candidate là một Generation — ghép lại thành một chuỗi JSON.
        StringBuilder text = new StringBuilder();
        for (Generation g : response.getResults()) {
            if (g.getOutput() != null && g.getOutput().getText() != null) {
                text.append(g.getOutput().getText());
            }
        }
        if (text.isEmpty()) {
            throw new AiClientException("AI_EMPTY_RESPONSE", true);
        }
        try {
            AiPlanSet set = objectMapper.readValue(text.toString(), AiPlanSet.class);
            if (set.plans() == null) {
                throw new AiClientException("AI_SCHEMA_MISMATCH", true);
            }
            return set;
        } catch (JsonProcessingException e) {
            throw new AiClientException("AI_INVALID_JSON", true, e);
        }
    }

    /**
     * Spring AI bọc lỗi SDK trong {@code RuntimeException("Failed to generate content")} ⇒ tìm nguyên nhân gốc.
     * 408/429/5xx và lỗi mạng ⇒ thử lại được; 4xx khác (khoá sai, model không tồn tại, tham số sai) ⇒ không.
     */
    static AiClientException translate(RuntimeException e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ApiException api) {
                int code = api.code();
                String message = api.message() == null ? "" : api.message();
                if (message.length() > MAX_ERROR_LENGTH) {
                    message = message.substring(0, MAX_ERROR_LENGTH);
                }
                log.warn("Gemini API error code={} status={} message={}", code, api.status(), message);
                boolean retryable = code == 408 || code == 429 || code >= 500;
                return new AiClientException(("AI_HTTP_" + code + " " + api.status() + " " + message).trim(),
                        retryable, e);
            }
            if (t instanceof GenAiIOException) {
                log.warn("Gemini API unreachable: {}", t.getClass().getSimpleName());
                return new AiClientException("AI_TIMEOUT", true, e);
            }
        }
        log.warn("Gemini call failed: {}", e.getClass().getSimpleName());
        return new AiClientException("AI_PROVIDER_ERROR " + e.getClass().getSimpleName(), true, e);
    }

    private String toJson(AiPlanRequest request) {
        try {
            return objectMapper.writeValueAsString(request);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** JSON Schema đầu ra — khớp {@link AiPlanSet}. Spring AI chuyển sang {@code responseJsonSchema} của Gemini. */
    static Map<String, Object> outputSchema() {
        Map<String, Object> item = object(ordered(
                "placeId", Map.of("type", "string", "description", "id of a place from the request, e.g. P3"),
                "startTime", Map.of("type", "string", "description", "HH:mm, 24-hour"),
                "endTime", Map.of("type", "string", "description", "HH:mm, 24-hour, after startTime"),
                "note", Map.of("type", "string")));
        Map<String, Object> day = object(ordered(
                "dayNumber", Map.of("type", "integer"),
                "title", Map.of("type", "string"),
                "activities", Map.of("type", "array", "items", item)));
        Map<String, Object> plan = object(ordered("days", Map.of("type", "array", "items", day)));
        return object(ordered("plans", Map.of("type", "array", "items", plan)));
    }

    private static Map<String, Object> ordered(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    private static Map<String, Object> object(Map<String, Object> properties) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.copyOf(properties.keySet()));
        return schema;
    }
}
