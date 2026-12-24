package com.aitravelplanner.integrations.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Lời gọi Gemini {@code generateContent} với structured output, dùng chung cho mọi adapter AI (ADR-E03). Chỉ dẫn nằm ở
 * {@code systemInstruction}, dữ liệu là JSON trong phần nội dung riêng (AC-AI-02.4). Không log khoá, yêu cầu hay đầu ra
 * AI (AC-AI-04.5) — vì vậy ngoại lệ ném ra không kèm {@code cause} (thông điệp gốc có thể chứa thân phản hồi).
 */
final class GeminiClient {

    private static final String URI = "/v1beta/models/{model}:generateContent";
    private static final List<String> HARM_CATEGORIES = List.of("HARM_CATEGORY_HARASSMENT",
            "HARM_CATEGORY_HATE_SPEECH", "HARM_CATEGORY_SEXUALLY_EXPLICIT", "HARM_CATEGORY_DANGEROUS_CONTENT");

    /** Nội dung bị chặn: gọi lại cùng yêu cầu vô ích. */
    private static final Set<String> CONTENT_BLOCKED = Set.of("SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII",
            "RECITATION");

    /** Mã lỗi gRPC, {@code finishReason} và {@code blockReason} được phép xuất hiện trong log. */
    private static final Set<String> KNOWN_CODES = Set.of(
            "INVALID_ARGUMENT", "FAILED_PRECONDITION", "OUT_OF_RANGE", "UNAUTHENTICATED", "PERMISSION_DENIED",
            "NOT_FOUND", "ALREADY_EXISTS", "ABORTED", "RESOURCE_EXHAUSTED", "CANCELLED", "DATA_LOSS", "INTERNAL",
            "UNIMPLEMENTED", "UNAVAILABLE", "DEADLINE_EXCEEDED",
            "MAX_TOKENS", "SAFETY", "RECITATION", "LANGUAGE", "OTHER", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII",
            "MALFORMED_FUNCTION_CALL", "IMAGE_SAFETY", "FINISH_REASON_UNSPECIFIED", "BLOCK_REASON_UNSPECIFIED");

    private static final Logger log = LoggerFactory.getLogger(GeminiClient.class);
    /** Chữ thừa sau JSON là phản hồi hỏng, thử lại được (AC-AI-03.1). */
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private final RestClient client;
    private final String model;
    private final String apiKey;

    /** @param builder đã đặt {@code baseUrl} và thời gian chờ (xem {@link AiIntegrationConfig}) */
    GeminiClient(RestClient.Builder builder, String model, String apiKey) {
        this.client = builder.build();
        this.model = model;
        this.apiKey = apiKey;
    }

    String model() {
        return model;
    }

    /** @param feature tên dùng trong log; {@code maxOutputTokens} tính cả token suy luận */
    record Call(String feature, PlannerPrompt prompt, Map<String, Object> responseSchema, int maxOutputTokens) {
    }

    @FunctionalInterface
    interface JsonWriter {
        String write() throws JsonProcessingException;
    }

    @FunctionalInterface
    interface OutputParser<T> {
        T parse(String text) throws JsonProcessingException;
    }

    /** @param parser trả {@code null} hoặc ném {@link JsonProcessingException} ⇒ {@code output does not match schema} */
    <T> T generate(Call call, JsonWriter data, OutputParser<T> parser) {
        long started = System.nanoTime();
        JsonNode reply = null;
        try {
            reply = send(call, data);
            T output = parser.parse(text(reply));
            if (output == null) {
                throw new GeminiException("output does not match schema", true);
            }
            logCall(call, "ok", started, reply);
            return output;
        } catch (GeminiException e) {
            logCall(call, e.getMessage(), started, reply);
            throw e;
        } catch (JsonProcessingException e) {
            GeminiException failure = new GeminiException("output does not match schema", true);
            logCall(call, failure.getMessage(), started, reply);
            throw failure;
        }
    }

    private JsonNode send(Call call, JsonWriter data) {
        byte[] body;
        try {
            body = client.post()
                    .uri(URI, model)
                    .header("x-goog-api-key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(JSON.writeValueAsBytes(payload(call, data.write())))
                    .retrieve()
                    .body(byte[].class);
        } catch (RestClientResponseException e) {
            throw new GeminiException("http " + e.getStatusCode().value() + " "
                    + errorStatus(e.getResponseBodyAsByteArray()), !e.getStatusCode().is4xxClientError());
        } catch (RestClientException e) {
            throw new GeminiException("io " + e.getMostSpecificCause().getClass().getSimpleName(), true);
        } catch (JsonProcessingException e) {
            throw new GeminiException("request not serializable", true);
        }
        try {
            JsonNode node = body == null ? null : JSON.readTree(body);
            if (node == null || !node.isObject()) {
                throw new GeminiException("empty reply", true);
            }
            return node;
        } catch (IOException e) {
            throw new GeminiException("reply is not json", true);
        }
    }

    private static Map<String, Object> payload(Call call, String data) {
        return Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", call.prompt().instruction()))),
                "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", data)))),
                "safetySettings", HARM_CATEGORIES.stream()
                        .map(c -> Map.of("category", c, "threshold", "BLOCK_MEDIUM_AND_ABOVE"))
                        .toList(),
                "generationConfig", Map.of(
                        "responseMimeType", "application/json",
                        "responseSchema", call.responseSchema(),
                        "maxOutputTokens", call.maxOutputTokens(),
                        "thinkingConfig", Map.of("thinkingLevel", "low")));
    }

    private static String text(JsonNode reply) {
        String blocked = reply.path("promptFeedback").path("blockReason").asText("");
        if (!blocked.isEmpty()) {
            throw new GeminiException("prompt blocked " + code(blocked), false);
        }
        JsonNode candidate = reply.path("candidates").path(0);
        String finish = candidate.path("finishReason").asText("");
        if (!"STOP".equals(finish)) {
            throw new GeminiException("finish reason " + code(finish), !CONTENT_BLOCKED.contains(finish));
        }
        StringBuilder text = new StringBuilder();
        for (JsonNode part : candidate.path("content").path("parts")) {
            if (!part.path("thought").asBoolean(false)) {
                text.append(part.path("text").asText(""));
            }
        }
        return text.toString();
    }

    private static String errorStatus(byte[] body) {
        try {
            return code(JSON.readTree(body).path("error").path("status").asText(""));
        } catch (IOException e) {
            return "UNKNOWN";
        }
    }

    /** Chỉ giữ mã đã biết của Google; giá trị lạ thành UNKNOWN để không đưa chữ của phản hồi vào log. */
    private static String code(String value) {
        return KNOWN_CODES.contains(value) ? value : "UNKNOWN";
    }

    private void logCall(Call call, String outcome, long startedNanos, JsonNode reply) {
        JsonNode usage = reply == null ? JSON.createObjectNode() : reply.path("usageMetadata");
        log.info("gemini {} model={} prompt={} outcome={} latencyMs={} tokensIn={} tokensOut={} tokensThought={}",
                call.feature(), model, call.prompt().version(), outcome,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos),
                usage.path("promptTokenCount").asInt(), usage.path("candidatesTokenCount").asInt(),
                usage.path("thoughtsTokenCount").asInt());
    }

    /** Thông điệp chỉ gồm mã đã biết. */
    static final class GeminiException extends RuntimeException {

        private final boolean retryable;

        GeminiException(String message, boolean retryable) {
            super(message);
            this.retryable = retryable;
        }

        boolean isRetryable() {
            return retryable;
        }
    }
}
