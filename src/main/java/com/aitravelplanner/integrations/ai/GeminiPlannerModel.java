package com.aitravelplanner.integrations.ai;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bản thật của {@link PlannerModel} qua {@link GeminiClient} (ADR-E03). Chỉ gọi một lần; thử lại do pipeline quyết
 * (AC-AI-03.1).
 */
class GeminiPlannerModel implements PlannerModel {

    static final String PROMPT = "plan-options.v9.md";
    /** Yêu cầu AI trả đúng 3; pipeline vẫn nhận 1–3 và bỏ bản trùng hệt (TASK-011). */
    private static final int REQUESTED_OPTIONS = 3;
    /**
     * Chuyến dài hơn thì schema không khoá số phương án: khoá cả số phương án lẫn từ 12 ngày trở lên bị Gemini từ chối
     * (400, "too many states", BUG-013). Giữ khoá số ngày vì thiếu ngày làm hỏng cả phản hồi, thiếu phương án thì không.
     */
    private static final int MAX_DAYS_WITH_FIXED_OPTIONS = 10;
    /** Yêu cầu AI trả đúng số này mỗi ngày (TASK-042 FR-T042-1, BUG-009); ít hơn pipeline vẫn nhận. */
    private static final int EXTRAS_PER_DAY = 3;
    /** Tính cả token suy luận; chặn đầu ra chạy vô hạn. */
    private static final int MAX_OUTPUT_TOKENS = 16_384;
    /** Thứ tự cố định: đầu ra có cấu trúc đi theo thứ tự schema. */
    private static final List<String> DAY_FIELDS = List.of("dayIndex", "morning", "afternoon", "evening", "extra");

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

    private final GeminiClient gemini;
    private final PlannerPrompt prompt;

    /** @param builder đã đặt {@code baseUrl} và thời gian chờ (xem {@link AiIntegrationConfig}) */
    GeminiPlannerModel(RestClient.Builder builder, String model, String apiKey) {
        this.gemini = new GeminiClient(builder, model, apiKey);
        this.prompt = PlannerPrompt.load(PROMPT);
    }

    @Override
    public String modelId() {
        return gemini.model();
    }

    @Override
    public String promptVersion() {
        return prompt.version();
    }

    @Override
    public PlannerResponse plan(PlannerRequest request) {
        GeminiClient.Call call = new GeminiClient.Call("planner", prompt, responseSchema(request.calendarDays()),
                MAX_OUTPUT_TOKENS);
        try {
            return gemini.generate(call, () -> JSON.writeValueAsString(request),
                    text -> JSON.readValue(text, PlannerResponse.class));
        } catch (GeminiClient.GeminiException e) {
            throw new PlannerModelException(e.getMessage(), e.isRetryable());
        }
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
        Map<String, Object> options = calendarDays > MAX_DAYS_WITH_FIXED_OPTIONS
                ? Map.of("type", "ARRAY", "items", option)
                : Map.of("type", "ARRAY", "items", option,
                        "minItems", REQUESTED_OPTIONS, "maxItems", REQUESTED_OPTIONS);
        return Map.of("type", "OBJECT",
                "properties", Map.of("options", options),
                "required", List.of("options"));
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
