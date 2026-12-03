package com.aitravelplanner.integrations.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.google.genai.errors.ClientException;
import com.google.genai.errors.GenAiIOException;
import com.google.genai.errors.ServerException;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;

/** Kiểm prompt gửi Gemini (qua Spring AI) và cách đọc kết quả, trên ChatModel giả (không gọi mạng thật). */
class GeminiItineraryAiClientTest {

    private static final String PLAN = "{\"plans\":[{\"days\":[{\"dayNumber\":1,\"title\":\"Ngày 1\",\"activities\":"
            + "[{\"placeId\":\"P1\",\"startTime\":\"08:00\",\"endTime\":\"09:00\",\"note\":\"\"}]}]}]}";

    /** Như ObjectMapper của Spring Boot (bản production dùng): bỏ qua trường lạ. */
    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private final AtomicReference<Prompt> sent = new AtomicReference<>();

    private GeminiItineraryAiClient client(Function<Prompt, ChatResponse> behaviour) {
        ChatModel fake = prompt -> {
            sent.set(prompt);
            return behaviour.apply(prompt);
        };
        return new GeminiItineraryAiClient(fake, "gemini-test", "SYSTEM PROMPT", mapper);
    }

    private static ChatResponse reply(String finishReason, String... parts) {
        ChatGenerationMetadata metadata = ChatGenerationMetadata.builder().finishReason(finishReason).build();
        return new ChatResponse(java.util.Arrays.stream(parts)
                .map(p -> new Generation(new AssistantMessage(p), metadata))
                .toList());
    }

    private static AiPlanRequest request() {
        return new AiPlanRequest(LocalDate.of(2026, 12, 10), 1, 1_000_000L, 900_000L, 2, "comfort", List.of("food"),
                null, null, null, 3, List.of(new AiPlanRequest.DayWindow(1, "08:00", "18:00", true, true)),
                List.of(new AiPlanRequest.Candidate("P1", "Hồ Xuân Hương", "ATTRACTION", 60, 0L, null, null, null, null,
                        60, List.of("nature"))),
                List.of(), List.of());
    }

    @Test
    void sendsSystemPromptTripJsonAndJsonSchema_parsesDraft() throws Exception {
        AiPlanSet set = client(p -> reply("STOP", PLAN)).propose(request());

        assertThat(set.plans()).hasSize(1);
        assertThat(set.plans().get(0).days().get(0).activities().get(0).placeId()).isEqualTo("P1");

        Prompt prompt = sent.get();
        assertThat(prompt.getInstructions()).extracting(m -> m.getMessageType())
                .containsExactly(MessageType.SYSTEM, MessageType.USER);
        assertThat(prompt.getInstructions().get(0).getText()).isEqualTo("SYSTEM PROMPT");
        JsonNode user = mapper.readTree(prompt.getInstructions().get(1).getText());
        assertThat(user.path("dayCount").asInt()).isEqualTo(1);
        assertThat(user.path("places").get(0).path("id").asText()).isEqualTo("P1");
        assertThat(user.path("maxPlans").asInt()).isEqualTo(3);
        assertThat(user.path("dayWindows").get(0).path("earliestStart").asText()).isEqualTo("08:00");
        assertThat(user.has("departureTime")).as("AI không nhận giờ đi thô, chỉ nhận khung giờ Java đã tính").isFalse();
        assertThat(user.has("tripType")).isFalse();
        assertThat(user.toString()).as("không gửi email/họ tên").doesNotContain("@");

        GoogleGenAiChatOptions options = (GoogleGenAiChatOptions) prompt.getOptions();
        assertThat(options.getModel()).isEqualTo("gemini-test");
        assertThat(options.getResponseMimeType()).isEqualTo("application/json");
        JsonNode schema = mapper.readTree(options.getResponseSchema());
        assertThat(schema.path("required").toString()).isEqualTo("[\"plans\"]");
        assertThat(schema.at("/properties/plans/items/required").toString()).isEqualTo("[\"days\"]");
        assertThat(schema.at("/properties/plans/items/properties/days/items/properties/activities/items/required").toString())
                .isEqualTo("[\"placeId\",\"startTime\",\"endTime\",\"note\"]");
    }

    @Test
    void jsonSplitAcrossParts_isJoined() {
        int cut = PLAN.length() / 2;
        AiPlanSet set = client(p -> reply("STOP", PLAN.substring(0, cut), PLAN.substring(cut))).propose(request());
        assertThat(set.plans()).hasSize(1);
    }

    @Test
    void badOutput_isRetryable() {
        assertThatThrownBy(() -> client(p -> reply("STOP", "not json")).propose(request()))
                .isInstanceOfSatisfying(AiClientException.class, e -> {
                    assertThat(e.getMessage()).isEqualTo("AI_INVALID_JSON");
                    assertThat(e.retryable()).isTrue();
                });
        assertThatThrownBy(() -> client(p -> reply("STOP", "{\"foo\":1}")).propose(request()))
                .isInstanceOfSatisfying(AiClientException.class,
                        e -> assertThat(e.getMessage()).isEqualTo("AI_SCHEMA_MISMATCH"));
        assertThatThrownBy(() -> client(p -> reply("MAX_TOKENS", "{\"days\":[")).propose(request()))
                .isInstanceOfSatisfying(AiClientException.class, e -> {
                    assertThat(e.getMessage()).isEqualTo("AI_OUTPUT_TRUNCATED");
                    assertThat(e.retryable()).isTrue();
                });
    }

    @Test
    void safetyBlock_isRefusal_notRetryable() {
        assertThatThrownBy(() -> client(p -> reply("SAFETY", "")).propose(request()))
                .isInstanceOfSatisfying(AiClientException.class, e -> {
                    assertThat(e.getMessage()).startsWith("AI_REFUSAL");
                    assertThat(e.retryable()).isFalse();
                });
    }

    @Test
    void providerErrors_mapToRetryableOrNot() {
        // Spring AI bọc lỗi SDK trong RuntimeException("Failed to generate content", cause)
        assertThat(errorOf(new ClientException(400, "INVALID_ARGUMENT", "API key not valid")))
                .satisfies(e -> {
                    assertThat(e.getMessage()).startsWith("AI_HTTP_400 INVALID_ARGUMENT");
                    assertThat(e.retryable()).isFalse();
                });
        assertThat(errorOf(new ClientException(404, "NOT_FOUND", "models/gemini-1.5-flash is not found")).retryable())
                .isFalse();
        assertThat(errorOf(new ClientException(429, "RESOURCE_EXHAUSTED", "quota")).retryable()).isTrue();
        assertThat(errorOf(new ServerException(503, "UNAVAILABLE", "overloaded")).retryable()).isTrue();
        assertThat(errorOf(new GenAiIOException("timeout")))
                .satisfies(e -> {
                    assertThat(e.getMessage()).isEqualTo("AI_TIMEOUT");
                    assertThat(e.retryable()).isTrue();
                });
    }

    private AiClientException errorOf(RuntimeException sdkError) {
        try {
            client(p -> {
                throw new RuntimeException("Failed to generate content", sdkError);
            }).propose(request());
        } catch (AiClientException e) {
            return e;
        }
        throw new AssertionError("expected AiClientException");
    }
}
