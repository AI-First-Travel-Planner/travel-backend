package com.aitravelplanner.integrations.ai;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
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
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Bản thật của {@link PlannerModel}: Gemini {@code generateContent} với structured output, gọi REST (ADR-E03).
 * Chỉ gọi một lần; thử lại do pipeline quyết (AC-AI-03.1). Chỉ dẫn nằm ở {@code systemInstruction}, dữ liệu chuyến đi
 * là JSON trong phần nội dung riêng (AC-AI-02.4). Không log khoá, yêu cầu hay đầu ra AI (AC-AI-04.5) — vì vậy ngoại lệ
 * ném ra không kèm {@code cause} (thông điệp gốc có thể chứa thân phản hồi).
 */
class GeminiPlannerModel implements PlannerModel {

    static final String PROMPT = "plan-options.v9.md";
    private static final String URI = "/v1beta/models/{model}:generateContent";
    /** Yêu cầu AI trả đúng 3; pipeline vẫn nhận 1–3 và bỏ bản trùng hệt (TASK-011). */
    private static final int REQUESTED_OPTIONS = 3;
    /** Yêu cầu AI trả đúng số này mỗi ngày (TASK-042 FR-T042-1, BUG-009); ít hơn pipeline vẫn nhận. */
    private static final int EXTRAS_PER_DAY = 3;
    /** Tính cả token suy luận; chặn đầu ra chạy vô hạn. */
    private static final int MAX_OUTPUT_TOKENS = 16_384;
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

    /** Thứ tự cố định: đầu ra có cấu trúc đi theo thứ tự schema. */
    private static final List<String> DAY_FIELDS = List.of("dayIndex", "morning", "afternoon", "evening", "extra");

    private static final Logger log = LoggerFactory.getLogger(GeminiPlannerModel.class);
    private static final JsonMapper JSON = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            // Không ép kiểu, không bỏ qua chữ thừa sau JSON: sai schema là lỗi, pipeline thử lại (AC-AI-03.1)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .addModule(new SimpleModule().addDeserializer(UUID.class, new PlaceIdDeserializer()))
            .build();

    private final RestClient client;
    private final String model;
    private final String apiKey;
    private final PlannerPrompt prompt;

    /** @param builder đã đặt {@code baseUrl} và thời gian chờ (xem {@link AiIntegrationConfig}) */
    GeminiPlannerModel(RestClient.Builder builder, String model, String apiKey) {
        this.client = builder.build();
        this.model = model;
        this.apiKey = apiKey;
        this.prompt = PlannerPrompt.load(PROMPT);
    }

    @Override
    public String modelId() {
        return model;
    }

    @Override
    public String promptVersion() {
        return prompt.version();
    }

    @Override
    public PlannerResponse plan(PlannerRequest request) {
        long started = System.nanoTime();
        JsonNode reply = null;
        try {
            reply = call(request);
            PlannerResponse response = parse(reply);
            logCall("ok", started, reply);
            return response;
        } catch (PlannerModelException e) {
            logCall(e.getMessage(), started, reply);
            throw e;
        }
    }

    private JsonNode call(PlannerRequest request) {
        byte[] body;
        try {
            body = client.post()
                    .uri(URI, model)
                    .header("x-goog-api-key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(JSON.writeValueAsBytes(payload(request)))
                    .retrieve()
                    .body(byte[].class);
        } catch (RestClientResponseException e) {
            throw new PlannerModelException("http " + e.getStatusCode().value() + " "
                    + errorStatus(e.getResponseBodyAsByteArray()), !e.getStatusCode().is4xxClientError());
        } catch (RestClientException e) {
            throw new PlannerModelException("io " + e.getMostSpecificCause().getClass().getSimpleName());
        } catch (JsonProcessingException e) {
            throw new PlannerModelException("request not serializable");
        }
        try {
            JsonNode node = body == null ? null : JSON.readTree(body);
            if (node == null || !node.isObject()) {
                throw new PlannerModelException("empty reply");
            }
            return node;
        } catch (IOException e) {
            throw new PlannerModelException("reply is not json");
        }
    }

    private Map<String, Object> payload(PlannerRequest request) throws JsonProcessingException {
        return Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", prompt.instruction()))),
                "contents", List.of(Map.of("role", "user",
                        "parts", List.of(Map.of("text", JSON.writeValueAsString(request))))),
                "safetySettings", HARM_CATEGORIES.stream()
                        .map(c -> Map.of("category", c, "threshold", "BLOCK_MEDIUM_AND_ABOVE"))
                        .toList(),
                "generationConfig", Map.of(
                        "responseMimeType", "application/json",
                        "responseSchema", responseSchema(request.calendarDays()),
                        "maxOutputTokens", MAX_OUTPUT_TOKENS,
                        "thinkingConfig", Map.of("thinkingLevel", "low")));
    }

    /** Schema đầu ra TASK-011 §5.2, {@code extra} TASK-042 §5: không có giờ, giá, chi phí, xếp hạng, cờ hợp lệ (AC-AI-02.3). */
    private static Map<String, Object> responseSchema(int calendarDays) {
        Map<String, Object> slot = Map.of("type", "ARRAY", "items", Map.of("type", "STRING"));
        Map<String, Object> day = Map.of("type", "OBJECT",
                "properties", Map.of("dayIndex", Map.of("type", "INTEGER"),
                        "morning", slot, "afternoon", slot, "evening", slot,
                        "extra", Map.of("type", "ARRAY", "items", Map.of("type", "STRING"),
                                "minItems", EXTRAS_PER_DAY, "maxItems", EXTRAS_PER_DAY)),
                "required", DAY_FIELDS, "propertyOrdering", DAY_FIELDS);
        Map<String, Object> option = Map.of("type", "OBJECT",
                "properties", Map.of("days", Map.of("type", "ARRAY", "items", day,
                        "minItems", calendarDays, "maxItems", calendarDays)),
                "required", List.of("days"));
        return Map.of("type", "OBJECT",
                "properties", Map.of("options", Map.of("type", "ARRAY", "items", option,
                        "minItems", REQUESTED_OPTIONS, "maxItems", REQUESTED_OPTIONS)),
                "required", List.of("options"));
    }

    private static PlannerResponse parse(JsonNode reply) {
        String blocked = reply.path("promptFeedback").path("blockReason").asText("");
        if (!blocked.isEmpty()) {
            throw new PlannerModelException("prompt blocked " + code(blocked), false);
        }
        JsonNode candidate = reply.path("candidates").path(0);
        String finish = candidate.path("finishReason").asText("");
        if (!"STOP".equals(finish)) {
            throw new PlannerModelException("finish reason " + code(finish), !CONTENT_BLOCKED.contains(finish));
        }
        StringBuilder text = new StringBuilder();
        for (JsonNode part : candidate.path("content").path("parts")) {
            if (!part.path("thought").asBoolean(false)) {
                text.append(part.path("text").asText(""));
            }
        }
        try {
            PlannerResponse response = JSON.readValue(text.toString(), PlannerResponse.class);
            if (response == null) {
                throw new PlannerModelException("output does not match schema");
            }
            return response;
        } catch (JsonProcessingException e) {
            throw new PlannerModelException("output does not match schema");
        }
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

    private void logCall(String outcome, long startedNanos, JsonNode reply) {
        JsonNode usage = reply == null ? JSON.createObjectNode() : reply.path("usageMetadata");
        log.info("gemini planner model={} prompt={} outcome={} latencyMs={} tokensIn={} tokensOut={} tokensThought={}",
                model, prompt.version(), outcome, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos),
                usage.path("promptTokenCount").asInt(), usage.path("candidatesTokenCount").asInt(),
                usage.path("thoughtsTokenCount").asInt());
    }

    /**
     * ID không phải UUID chuẩn ⇒ null ⇒ pipeline loại như ID lạ, giữ phần còn lại (AC-BE-22.2). Không dùng bộ đọc mặc
     * định của Jackson: chuỗi 36 hoặc 24 ký tự sai định dạng làm nó bỏ cả phản hồi.
     */
    private static final class PlaceIdDeserializer extends StdDeserializer<UUID> {

        PlaceIdDeserializer() {
            super(UUID.class);
        }

        @Override
        public UUID deserialize(JsonParser parser, DeserializationContext ctxt) throws IOException {
            if (!parser.hasToken(JsonToken.VALUE_STRING)) {
                return (UUID) ctxt.handleUnexpectedToken(UUID.class, parser);
            }
            String text = parser.getText();
            try {
                UUID id = UUID.fromString(text);
                return id.toString().equalsIgnoreCase(text) ? id : null;
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }
}
