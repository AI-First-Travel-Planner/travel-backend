package com.aitravelplanner.integrations.ai;

import com.aitravelplanner.integrations.ai.AssistantModel.Activity;
import com.aitravelplanner.integrations.ai.AssistantModel.AssistantModelException;
import com.aitravelplanner.integrations.ai.AssistantModel.Change;
import com.aitravelplanner.integrations.ai.AssistantModel.Stay;
import com.aitravelplanner.integrations.ai.AssistantModel.Choice;
import com.aitravelplanner.integrations.ai.AssistantModel.Day;
import com.aitravelplanner.integrations.ai.AssistantModel.Operation;
import com.aitravelplanner.integrations.ai.AssistantModel.Outcome;
import com.aitravelplanner.integrations.ai.AssistantModel.PlaceInfo;
import com.aitravelplanner.integrations.ai.AssistantModel.Reply;
import com.aitravelplanner.integrations.ai.AssistantModel.Request;
import com.aitravelplanner.integrations.ai.AssistantModel.Suggestion;
import com.aitravelplanner.integrations.ai.AssistantModel.Trip;
import com.aitravelplanner.integrations.ai.AssistantModel.Turn;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-073 §10 TC-07 — adapter Gemini của La Cà với máy chủ HTTP giả, không gọi ra ngoài. */
@ExtendWith(OutputCaptureExtension.class)
class GeminiAssistantModelTest {

    static final String QUESTION = "Ngày 1 bắt đầu muộn hơn, gọi mình là Bình nhé";
    static final UUID PLACE_1 = UUID.randomUUID();
    static final UUID PLACE_2 = UUID.randomUUID();
    static final UUID ACTIVITY = UUID.randomUUID();
    static final ObjectMapper JSON = new ObjectMapper();

    HttpServer server;
    volatile int status = 200;
    volatile String reply = "";
    volatile String seenBody;
    LocalTime earliestStart;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            seenBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
            exchange.sendResponseHeaders(status, 0);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    Reply ask() {
        return new GeminiAssistantModel(AiIntegrationConfig.httpClient(
                "http://localhost:" + server.getAddress().getPort(), Duration.ofSeconds(5)), "gemini-test", "test-key")
                .reply(new Request(LocalDate.of(2026, 12, 21), LocalTime.of(9, 5), QUESTION,
                        List.of(new Turn(true, "Chào"), new Turn(false, "Chào bạn")),
                        new Trip(List.of("Đà Nẵng"), LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 23),
                                LocalTime.of(8, 30), earliestStart, null,
                                List.of(new Day(1, LocalDate.of(2026, 12, 23), "Đà Nẵng",
                                        List.of(new Activity(ACTIVITY, "Nơi 1", LocalTime.of(9, 0),
                                                LocalTime.of(10, 0), true)),
                                        new Choice(PLACE_2, "Quán 2", 80_000L), null,
                                        List.of(new Choice(PLACE_1, "Cà phê 1", null))),
                                        new Day(2, LocalDate.of(2026, 12, 24), "Đà Nẵng", null, null, null, null)),
                                List.of(new Stay("Đà Nẵng", null))),
                        List.of(place(PLACE_1, "Nơi 1"), place(PLACE_2, "Nơi 2"),
                                place(UUID.randomUUID(), "Quán chuỗi"), place(UUID.randomUUID(), "Quán chuỗi"))));
    }

    static PlaceInfo place(UUID id, String name) {
        return new PlaceInfo(id, name, "Đà Nẵng", "attraction", List.of("beach"), null, "T2-CN 08:00-17:00", 60, 50_000L,
                "per_person", null);
    }

    void output(String text) throws IOException {
        reply = GeminiPlannerModelTest.envelope(text, "STOP");
    }

    @Test
    void request_shortIdsInsteadOfUuid_questionOnlyInData() throws IOException {
        output("{\"outcome\":\"UNSUPPORTED\",\"text\":\"\",\"suggestions\":[],\"changes\":[]}");

        ask();

        JsonNode body = JSON.readTree(seenBody);
        // Gemini thật trả 400 "too many states" khi mảng này có maxItems
        assertThat(body.at("/generationConfig/responseSchema/properties/changes").has("items")).isTrue();
        assertThat(body.at("/generationConfig/responseSchema/properties/changes").has("maxItems")).isFalse();
        assertThat(body.at("/systemInstruction/parts/0/text").asText()).contains("La Cà").doesNotContain(QUESTION);
        String text = body.at("/contents/0/parts/0/text").asText();
        assertThat(text).doesNotContain(PLACE_1.toString()).doesNotContain(ACTIVITY.toString());
        JsonNode data = JSON.readTree(text);
        assertThat(data.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("today", "now", "question", "history", "trip", "places");
        assertThat(data.path("question").asText()).isEqualTo(QUESTION);
        assertThat(data.path("now").asText()).isEqualTo("09:05");
        assertThat(data.at("/history/1/from").asText()).isEqualTo("la_ca");
        assertThat(data.at("/trip/days/0/activities/0/id").asText()).isEqualTo("a1");
        assertThat(data.at("/trip/days/0/activities/0/isPinned").asBoolean()).isTrue();
        assertThat(data.at("/trip/days/0/lunch/priceVnd").asLong()).isEqualTo(80_000);
        assertThat(data.at("/trip/days/0/cafes/0/name").asText()).isEqualTo("Cà phê 1");
        // TASK-081: quán đang chọn có mã riêng để AI nêu quán cà phê bị thay, bị bỏ
        assertThat(data.at("/trip/days/0/cafes/0/id").asText()).isEqualTo("q2");
        assertThat(data.at("/places/0/selected").asBoolean()).isTrue();
        assertThat(data.at("/places/2/selected").asBoolean()).isFalse();
        assertThat(data.at("/trip/lodging/0/destination").asText()).isEqualTo("Đà Nẵng");
        assertThat(data.at("/trip/lodging/0/selected").isNull()).isTrue();
        assertThat(data.at("/trip/days")).hasSize(1);
        assertThat(data.at("/trip/daysNote").asText()).contains("ngày 2").doesNotContain("ngày 1");
        assertThat(data.at("/places/1/id").asText()).isEqualTo("p2");
        assertThat(data.at("/places/1/priceUnit").asText()).isEqualTo("per_person");
        assertThat(data.at("/places/1/rating").isNull()).isTrue();
        assertThat(data.at("/trip/departureTime").asText()).isEqualTo("08:30");
        assertThat(data.at("/trip/returnTime").isNull()).isTrue();
    }

    /** TASK-178 TC-04: câu lệnh v2, giờ sớm nhất của ngày đầu do code tính; {@code null} vẫn gửi để AI biết là không chặn. */
    @Test
    void request_earliestStart_withPromptV2(CapturedOutput log) throws IOException {
        output("{\"outcome\":\"UNSUPPORTED\",\"text\":\"\",\"suggestions\":[],\"changes\":[]}");

        earliestStart = LocalTime.of(13, 0);
        ask();
        JsonNode limited = JSON.readTree(seenBody);
        earliestStart = null;
        ask();
        JsonNode open = JSON.readTree(seenBody);

        assertThat(sentTrip(limited).path("earliestStart").asText()).isEqualTo("13:00");
        assertThat(sentTrip(open).has("earliestStart")).isTrue();
        assertThat(sentTrip(open).path("earliestStart").isNull()).isTrue();
        assertThat(open.at("/systemInstruction/parts/0/text").asText())
                .isEqualTo(PlannerPrompt.load("assistant.v3.md").instruction()).contains("`earliestStart`");
        assertThat(log.getAll()).contains("prompt=v3").doesNotContain("trợ lý du lịch trong nước");
    }

    private static JsonNode sentTrip(JsonNode body) throws IOException {
        return JSON.readTree(body.at("/contents/0/parts/0/text").asText()).path("trip");
    }

    @Test
    void change_idsMappedBack_unknownBecomeNull() throws IOException {
        output("""
                {"outcome":"CHANGE","text":"","suggestions":[],"changes":[
                 {"operation":"SET_TIME","activityId":"a1","placeId":null,"dayIndex":null,"startTime":"10:00","endTime":null},
                 {"operation":"REPLACE_PLACE","activityId":"a9","placeId":"p2","dayIndex":null,"startTime":"9:05","endTime":null}]}""");

        Reply r = ask();

        assertThat(r.outcome()).isEqualTo(Outcome.CHANGE);
        assertThat(r.changes()).containsExactly(
                new Change(Operation.SET_TIME, ACTIVITY, null, null, LocalTime.of(10, 0), null),
                new Change(Operation.REPLACE_PLACE, null, PLACE_2, null, LocalTime.of(9, 5), null));
    }

    @Test
    void answer_suggestionsMapped_missingArraysAreEmpty() throws IOException {
        output("{\"outcome\":\"ANSWER\",\"text\":\"Có nhé\",\"suggestions\":[{\"placeId\":\"p1\",\"reason\":\"Đẹp\"},"
                + "{\"placeId\":\"p7\",\"reason\":\"bịa\"}]}");

        Reply r = ask();

        assertThat(r.text()).isEqualTo("Có nhé");
        assertThat(r.suggestions()).containsExactly(new Suggestion(PLACE_1, "Đẹp"), new Suggestion(null, "bịa"));
        assertThat(r.changes()).isEmpty();
    }

    /** Giờ hỏng không được lặng lẽ thành "giữ nguyên giờ cũ". */
    @Test
    void unreadableTime_retryable() throws IOException {
        output("{\"outcome\":\"CHANGE\",\"text\":\"\",\"suggestions\":[],\"changes\":[{\"operation\":\"SET_TIME\","
                + "\"activityId\":\"a1\",\"startTime\":\"25:99\",\"endTime\":\"10:30\"}]}");

        assertThatThrownBy(this::ask).isInstanceOfSatisfying(AssistantModelException.class,
                e -> assertThat(e.isRetryable()).isTrue());
    }

    /** Mô hình chép tên thay mã: nhận khi khớp đúng một nơi đã gửi, tên lạ vẫn bị bỏ. */
    @Test
    void placeNameInsteadOfId_acceptedOnlyWhenExactlyOneMatch() throws IOException {
        output("{\"outcome\":\"ANSWER\",\"text\":\"Có nhé\",\"suggestions\":[{\"placeId\":\"Nơi 2\",\"reason\":\"a\"},"
                + "{\"placeId\":\"Nơi 9\",\"reason\":\"b\"},{\"placeId\":\"Quán chuỗi\",\"reason\":\"c\"}]}");

        assertThat(ask().suggestions()).extracting(Suggestion::placeId).containsExactly(PLACE_2, null, null);
    }

    @Test
    void badOutput_or5xx_retryable_4xx_not_noContentLeaks(CapturedOutput log) throws IOException {
        output("{\"outcome\":\"SOMETHING\"}");
        assertThatThrownBy(this::ask).isInstanceOfSatisfying(AssistantModelException.class,
                e -> assertThat(e.isRetryable()).isTrue()).hasNoCause().hasMessage("output does not match schema");
        output("{\"text\":\"thiếu outcome\"}");
        assertThatThrownBy(this::ask).isInstanceOf(AssistantModelException.class);

        status = 503;
        reply = "{\"error\":{\"status\":\"UNAVAILABLE\",\"message\":\"secret detail\"}}";
        assertThatThrownBy(this::ask).isInstanceOfSatisfying(AssistantModelException.class,
                e -> assertThat(e.isRetryable()).isTrue()).hasMessage("http 503 UNAVAILABLE");

        status = 400;
        assertThatThrownBy(this::ask).isInstanceOfSatisfying(AssistantModelException.class,
                e -> assertThat(e.isRetryable()).isFalse());

        assertThat(log.getAll()).contains("gemini assistant").doesNotContain(QUESTION).doesNotContain("Bình")
                .doesNotContain("test-key").doesNotContain("secret detail").doesNotContain("thiếu outcome");
    }

    /** TASK-205 TC-09: hỏi chung dùng câu lệnh, schema riêng; ngày giờ sai định dạng thì coi như không nói. */
    @Test
    void task205_tc09_chat_sendsKnownPlan_readsPlan() throws Exception {
        String out = "{\"outcome\":\"ANSWER\",\"plan\":{\"intent\":\"PLAN\",\"destinations\":[\"Huế\"],"
                + "\"unknownDestination\":false,\"startDate\":\"2027-01-08\",\"endDate\":\"mai\",\"dayCount\":3,"
                + "\"budgetVnd\":5000000,\"departureTime\":\"7h\",\"returnTime\":null,\"travelerCount\":2,"
                + "\"interests\":[\"beach\"],\"preferredTransport\":null,\"intercityTransport\":\"train\"},"
                + "\"text\":\"Vui đó!\",\"suggestions\":[]}";
        reply = JSON.writeValueAsString(java.util.Map.of("candidates", List.of(java.util.Map.of("finishReason", "STOP",
                "content", java.util.Map.of("parts", List.of(java.util.Map.of("text", out)))))));
        AssistantModel.Plan known = new AssistantModel.Plan(AssistantModel.Intent.PLAN, List.of("Huế"), false, null,
                null, 3, null, null, null, null, List.of(), null, null);

        AssistantModel.Plan plan = new GeminiAssistantModel(AiIntegrationConfig.httpClient(
                "http://localhost:" + server.getAddress().getPort(), Duration.ofSeconds(5)), "gemini-test", "test-key")
                .reply(new Request(LocalDate.of(2026, 12, 31), LocalTime.of(9, 5), "thứ Sáu tuần sau", List.of(), null,
                        List.of(), new AssistantModel.Draft(List.of("Huế", "Vũng Tàu"), known))).plan();

        assertThat(plan.startDate()).isEqualTo(LocalDate.of(2027, 1, 8));
        assertThat(plan.endDate()).isNull();
        assertThat(plan.departureTime()).isNull();
        assertThat(plan.budgetVnd()).isEqualTo(5_000_000L);
        assertThat(plan.intercityTransport()).isEqualTo("train");
        assertThat(seenBody).contains("2027-01-08 thứ Sáu", "knownPlan", "supportedDestinations",
                "unknownDestination").doesNotContain("activityId");
    }
}
