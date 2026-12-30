package com.aitravelplanner.assistant.application;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.assistant.persistence.AssistantRepository;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.integrations.ai.AssistantModel;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.itinerary.application.ItineraryService;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P04;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P07_LODGING;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.DA_NANG;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** TASK-073 §10 TC-08 → TC-16 — Trợ lý La Cà với Postgres thật, AI giả. */
@WebLayerTest
class AssistantIT {

    static final UUID USER_A = MockAccountSeeder.USER_A_ID;

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    AssistantRepository repository;
    @Autowired
    ReplyRunner runner;
    @Autowired
    AssistantMaintenance maintenance;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    ObjectMapper json;
    @Autowired
    PlaceService places;
    @Autowired
    @Qualifier(AssistantExecutorConfig.ASSISTANT_EXECUTOR)
    ThreadPoolTaskExecutor executor;

    @Autowired
    AssistantService assistant;
    @Autowired
    ItineraryService itineraries;
    @Autowired
    AssistantModel model;
    @Autowired
    Clock clock;

    @BeforeEach
    void reset() {
        TestData.reset(jdbc);
    }

    /** Chờ việc nền của test này xong để không ghi sang test sau. */
    @AfterEach
    void drain() throws Exception {
        for (int i = 0; i < 200 && executor.getActiveCount() + executor.getThreadPoolExecutor().getQueue().size() > 0;
             i++) {
            Thread.sleep(25);
        }
        TestData.reset(jdbc);
    }

    DocumentContext call(MockHttpServletRequestBuilder b, int status) throws Exception {
        MockHttpServletResponse r = mvc.perform(b).andReturn().getResponse();
        String body = r.getContentAsString(StandardCharsets.UTF_8);
        assertThat(r.getStatus()).as(body).isEqualTo(status);
        return JsonPath.parse(body);
    }

    static String body(Object conversationId, Object tripId, String text) {
        return "{\"conversationId\":" + quoted(conversationId) + ",\"tripId\":" + quoted(tripId) + ",\"text\":"
                + quoted(text) + "}";
    }

    static String quoted(Object v) {
        return v == null ? "null" : "\"" + v + "\"";
    }

    static MockHttpServletRequestBuilder send(String token, String key, String json) {
        return authed(post(ApiPaths.ASSISTANT_MESSAGES), token).header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON).content(json);
    }

    DocumentContext ask(Object conversationId, Object tripId, String text) throws Exception {
        return call(send(TOKEN_USER_A, UUID.randomUUID().toString(), body(conversationId, tripId, text)), 202);
    }

    /** Hỏi trạng thái như App tới khi hết {@code pending}. */
    DocumentContext awaitReply(DocumentContext sent) throws Exception {
        String id = sent.read("$.data.reply.id");
        for (int i = 0; i < 200; i++) {
            DocumentContext m = call(authed(get(ApiPaths.ASSISTANT_MESSAGE, id), TOKEN_USER_A), 200);
            if (!"pending".equals(m.read("$.data.status"))) {
                return m;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("still pending");
    }

    int used() {
        return jdbc.queryForObject("SELECT coalesce(sum(used), 0) FROM assistant_quota WHERE account_id = ?",
                Integer.class, USER_A);
    }

    int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    String status(UUID reply) {
        return jdbc.queryForObject("SELECT status FROM assistant_message WHERE id = ?", String.class, reply);
    }

    /** Lịch có chỗ ở 0208 (1.200.000/phòng/đêm) và quán 0209 (80.000/người) mỗi ngày. */
    String tripWithChoices() throws Exception {
        String trip = ItineraryTestSupport.createTrip(mvc, TOKEN_USER_A);
        UUID job = ItineraryTestSupport.insertJob(jdbc, trip, "succeeded");
        UUID option = ItineraryTestSupport.insertOption(jdbc, job, 1, "valid", List.of(a1, a2, b1), List.of(),
                LODGING_8, DINING_9);
        call(ItineraryTestSupport.select(trip, TOKEN_USER_A, UUID.randomUUID().toString(), job, option), 201);
        return trip;
    }

    /** TASK-079: tiền xem trước đúng bằng tiền sau khi áp dụng; gửi lại danh sách cũ là hoàn tác. */
    @Test
    void task079_changeLodging_previewMatchesApplied_thenUndone() throws Exception {
        String trip = tripWithChoices();
        DocumentContext before = call(ItineraryTestSupport.getItinerary(trip, TOKEN_USER_A), 200);

        DocumentContext reply = awaitReply(ask(null, trip, "Đổi khách sạn rẻ hơn"));

        assertThat(reply.read("$.data.proposal.changes[0].kind", String.class)).isEqualTo("change_lodging");
        assertThat(reply.read("$.data.proposal.changes[0].before.placeId", String.class)).isEqualTo(LODGING_8);
        assertThat(reply.read("$.data.proposal.changes[0].after.placeId", String.class)).isEqualTo(P07_LODGING);
        assertThat(reply.read("$.data.proposal.changes[0].after.startTime", Object.class)).isNull();
        assertThat(reply.read("$.data.proposal.cost.beforeVnd", Long.class))
                .isEqualTo(before.read("$.data.costEstimate.totalVnd", Long.class));
        assertThat(reply.read("$.data.proposal.cost.differenceVnd", Long.class))
                .isEqualTo(-660_000L); // 600.000 của một đêm và 10% dự phòng

        String days = json.writeValueAsString(reply.read("$.data.proposal.days"));
        String stays = json.writeValueAsString(reply.read("$.data.proposal.lodgingOptions"));
        DocumentContext saved = call(ItineraryTestSupport.putActivities(trip, TOKEN_USER_A,
                "{\"version\":1,\"days\":" + days + ",\"lodgingOptions\":" + stays + "}"), 200);
        assertThat(saved.read("$.data.costEstimate.totalVnd", Long.class))
                .isEqualTo(reply.read("$.data.proposal.cost.afterVnd", Long.class));
        assertThat(saved.read("$.data.lodgingOptions[0].choices[*].place.id", List.class))
                .isEqualTo(List.of(P07_LODGING, LODGING_8));

        DocumentContext undone = call(ItineraryTestSupport.putActivities(trip, TOKEN_USER_A,
                "{\"version\":2,\"days\":" + days + ",\"lodgingOptions\":[{\"destinationId\":\"" + DA_NANG
                        + "\",\"placeIds\":[\"" + LODGING_8 + "\"]}]}"), 200);
        assertThat(undone.read("$.data.lodgingOptions", Object.class))
                .isEqualTo(before.read("$.data.lodgingOptions", Object.class));
        assertThat(undone.read("$.data.costEstimate.totalVnd", Long.class))
                .isEqualTo(before.read("$.data.costEstimate.totalVnd", Long.class));
    }

    /** Quán 0210 chưa có giá: không nêu chênh lệch; ngày khác giữ quán cũ. */
    /** TASK-081 FR-T081-3: nhờ đổi quán ăn mà không nêu bữa, ngày có cả trưa và tối ⇒ hỏi lại, hoàn lượt. */
    @Test
    void task081_tc03_changeDiningWithoutMeal_mealUnclear_refunded() throws Exception {
        String trip = tripWithChoices();

        DocumentContext reply = awaitReply(ask(null, trip, "Đổi quán ăn ngày 1"));

        assertThat(reply.read("$.data.status", String.class)).isEqualTo("unsupported");
        assertThat(reply.read("$.data.unsupportedReason", String.class)).isEqualTo("meal_unclear");
        assertThat(used()).isZero();
    }

    /**
     * TASK-081 TC-05: đổi quán tối → áp dụng → hoàn tác. Chỉ bữa tối có trong {@code meals}; quán tối mới chưa có giá
     * nên chênh lệch chưa xác định; hoàn tác gửi bữa tối với hai danh sách rỗng ⇒ quán và tổng tiền về như cũ.
     */
    @Test
    void task081_tc05_changeDinner_applyThenUndo_sameTotal() throws Exception {
        String trip = tripWithChoices();
        DocumentContext before = call(ItineraryTestSupport.getItinerary(trip, TOKEN_USER_A), 200);

        DocumentContext reply = awaitReply(ask(null, trip, "Đổi quán ăn tối ngày 1"));

        assertThat(reply.read("$.data.proposal.changes[0].kind", String.class)).isEqualTo("change_dining");
        assertThat(reply.read("$.data.proposal.changes[0].meal", String.class)).isEqualTo("dinner");
        assertThat(reply.read("$.data.proposal.changes[0].before", Object.class)).isNull();
        assertThat(reply.read("$.data.proposal.changes[0].after.placeId", String.class)).isEqualTo(DINING_10);
        assertThat(reply.read("$.data.proposal.cost.differenceVnd", Object.class)).isNull();
        assertThat(reply.read("$.data.proposal.days[0].meals", List.class)).isEqualTo(List.of(Map.of("meal", "dinner",
                "selectedPlaceIds", List.of(DINING_10), "alternativePlaceIds", List.of())));
        assertThat(reply.read("$.data.proposal.days[1].meals", Object.class)).isNull();

        String days = json.writeValueAsString(reply.read("$.data.proposal.days"));
        DocumentContext saved = call(ItineraryTestSupport.putActivities(trip, TOKEN_USER_A, put(1, days)), 200);
        assertThat(saved.read("$.data.days[0].diningOptions[*].meal", List.class)).isEqualTo(List.of("lunch",
                "dinner"));
        assertThat(saved.read("$.data.days[0].diningOptions[*].place.id", List.class))
                .isEqualTo(List.of(DINING_9, DINING_10));
        assertThat(saved.read("$.data.days[1].diningOptions[*].place.id", List.class)).isEqualTo(List.of(DINING_9));
        assertThat(saved.read("$.data.costEstimate.totalVnd", Long.class))
                .isEqualTo(reply.read("$.data.proposal.cost.afterVnd", Long.class));

        // Đề xuất chỉ đổi quán nên hoạt động như cũ; hoàn tác gửi bữa tối trước đó rỗng
        DocumentContext undo = JsonPath.parse(days).set("$[0].meals",
                List.of(Map.of("meal", "dinner", "selectedPlaceIds", List.of(), "alternativePlaceIds", List.of())));
        DocumentContext undone = call(ItineraryTestSupport.putActivities(trip, TOKEN_USER_A,
                put(saved.read("$.data.version", Integer.class), undo.jsonString())), 200);
        assertThat(undone.read("$.data.days[0].diningOptions[*].place.id", List.class)).isEqualTo(List.of(DINING_9));
        assertThat(undone.read("$.data.costEstimate.totalVnd", Long.class))
                .isEqualTo(before.read("$.data.costEstimate.totalVnd", Long.class));
    }

    /** TASK-081 FR-T081-5: đề xuất lưu trước v0.2 (ngày có {@code diningPlaceIds}) ⇒ luôn hết hạn khi đọc lại. */
    @Test
    void task081_tc10_legacyProposal_isExpired() throws Exception {
        String trip = tripWithChoices();
        DocumentContext reply = awaitReply(ask(null, trip, "Đổi khách sạn rẻ hơn"));
        assertThat(reply.read("$.data.proposal.isExpired", Boolean.class)).isFalse();
        String id = reply.read("$.data.id");

        jdbc.update("UPDATE assistant_message SET proposal = jsonb_set(proposal, '{days,0,diningPlaceIds}', ?::jsonb) "
                + "WHERE id = ?", "[\"" + DINING_9 + "\"]", UUID.fromString(id));

        DocumentContext again = call(authed(get(ApiPaths.ASSISTANT_MESSAGE, id), TOKEN_USER_A), 200);
        assertThat(again.read("$.data.proposal.isExpired", Boolean.class)).isTrue();
    }

    static final String LODGING_8 = "01900000-0000-7000-8000-0000000e0208";
    static final String DINING_9 = "01900000-0000-7000-8000-0000000e0209";
    static final String DINING_10 = "01900000-0000-7000-8000-0000000e0210";

    /** Ngày 1: P01 09–10, P02 11–12; ngày 2: P04 09–10:30. */
    String tripWithItinerary(Act... acts) throws Exception {
        String trip = ItineraryTestSupport.createTrip(mvc, TOKEN_USER_A);
        UUID job = ItineraryTestSupport.insertJob(jdbc, trip, "succeeded");
        UUID option = ItineraryTestSupport.insertOption(jdbc, job, 1, "valid", List.of(acts));
        call(ItineraryTestSupport.select(trip, TOKEN_USER_A, UUID.randomUUID().toString(), job, option), 201);
        return trip;
    }

    final Act a1 = Act.of(1, P01, "09:00", "10:00");
    final Act a2 = Act.of(1, P02, "11:00", "12:00");
    final Act b1 = Act.of(2, P04, "09:00", "10:30");

    /** Trả lời đang chờ, đã trừ một lượt, tạo lúc {@code at}; không giao cho thread pool. */
    UUID pending(Instant at) {
        UUID conversation = UuidV7.next();
        UUID reply = UuidV7.next();
        LocalDate day = AssistantRules.quotaDay(at);
        repository.insertConversation(conversation, USER_A, null, at);
        repository.charge(USER_A, day, 30);
        repository.insertUserMessage(UuidV7.next(), conversation, "Cuối tuần đi đâu?", at);
        repository.insertPendingReply(reply, conversation, day, at);
        return reply;
    }

    @Test
    void tc08_generalQuestion_answerWithPlaces_followUpInSameSession() throws Exception {
        DocumentContext sent = ask(null, null, "  Đà Nẵng có gì chơi?  ");
        assertThat(sent.read("$.data.reply.status", String.class)).isEqualTo("pending");
        assertThat(sent.read("$.data.quota.used", Integer.class)).isEqualTo(1);
        assertThat(sent.read("$.data.quota.remaining", Integer.class)).isEqualTo(29);

        DocumentContext reply = awaitReply(sent);
        assertThat(reply.read("$.data.status", String.class)).isEqualTo("completed");
        assertThat(reply.read("$.data.role", String.class)).isEqualTo("assistant");
        assertThat(reply.read("$.data.text", String.class)).isNotBlank();
        assertThat(reply.read("$.data.placeSuggestions", List.class)).hasSize(3);
        assertThat(reply.read("$.data.placeSuggestions[*].destinationName", List.class)).containsOnly("Đà Nẵng");
        assertThat(reply.read("$.data.placeSuggestions[0].place.type", String.class)).isNotNull();
        assertThat(reply.read("$.data.proposal", Object.class)).isNull();
        assertThat(used()).isEqualTo(1);

        String conversation = sent.read("$.data.conversationId");
        awaitReply(ask(conversation, null, "Còn chỗ nào nữa?"));
        assertThat(jdbc.queryForList("SELECT role FROM assistant_message ORDER BY seq", String.class))
                .containsExactly("user", "assistant", "user", "assistant");
        assertThat(jdbc.queryForList("SELECT content FROM assistant_message WHERE role = 'user' ORDER BY seq",
                String.class)).containsExactly("Đà Nẵng có gì chơi?", "Còn chỗ nào nữa?");
    }

    /** TASK-205 TC-08: gom qua nhiều tin, đủ thì sẵn sàng; hỏi chuyện khác không mất; bỏ ý định thì gom lại từ đầu. */
    @Test
    void task205_tc08_planTripInGeneralChat() throws Exception {
        DocumentContext sent = ask(null, null, "Lên lịch Đà Nẵng 3 ngày");
        String conversation = sent.read("$.data.conversationId");
        DocumentContext reply = awaitReply(sent);
        assertThat(reply.read("$.data.tripDraft.destinations[*].name", List.class)).containsExactly("Đà Nẵng");
        assertThat(reply.read("$.data.tripDraft.dayCount", Integer.class)).isEqualTo(3);
        assertThat(reply.read("$.data.tripDraft.missing", List.class)).containsExactly("startDate", "endDate",
                "budgetVnd");
        assertThat(reply.read("$.data.tripDraft.isReady", Boolean.class)).isFalse();

        java.time.LocalDate start = java.time.LocalDate.now(clock).plusDays(20);
        awaitReply(ask(conversation, null, start.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))));
        reply = awaitReply(ask(conversation, null, "Ở đó có gì chơi?"));
        assertThat(reply.read("$.data.tripDraft", Object.class)).isNull();

        reply = awaitReply(ask(conversation, null, "5 triệu"));
        assertThat(reply.read("$.data.tripDraft.isReady", Boolean.class)).isTrue();
        assertThat(reply.read("$.data.tripDraft.startDate", String.class)).isEqualTo(start.toString());
        assertThat(reply.read("$.data.tripDraft.endDate", String.class)).isEqualTo(start.plusDays(2).toString());
        assertThat(count("trip")).isZero();

        reply = awaitReply(ask(conversation, null, "Thôi không đi nữa"));
        assertThat(reply.read("$.data.tripDraft", Object.class)).isNull();
        reply = awaitReply(ask(conversation, null, "Lên lịch"));
        assertThat(reply.read("$.data.tripDraft.missing", List.class)).hasSize(4);
    }

    DocumentContext trips(String token) throws Exception {
        return call(authed(get(ApiPaths.ASSISTANT_TRIPS), token), 200);
    }

    DocumentContext history(String token, String trip, String query, int status) throws Exception {
        return call(authed(get(ApiPaths.ASSISTANT_TRIP_MESSAGES + query, trip), token), status);
    }

    /** TASK-206 TC-01, TC-02: chuyến đã chọn phương án có một dòng với lời chào, chưa tốn lượt; nhắn rồi thì vào một cuộc. */
    @Test
    void task206_tc01_tripConversation_oneRow_oneConversation() throws Exception {
        String noItinerary = ItineraryTestSupport.createTrip(mvc, TOKEN_USER_A);
        assertThat(trips(TOKEN_USER_A).read("$.data", List.class)).isEmpty();
        assertThat(history(TOKEN_USER_A, noItinerary, "", 404).read("$.error.code", String.class))
                .isEqualTo("ITINERARY_NOT_FOUND");

        String trip = tripWithChoices();
        DocumentContext list = trips(TOKEN_USER_A);
        assertThat(list.read("$.pagination.total", Integer.class)).isEqualTo(1);
        assertThat(list.read("$.data[0].tripId", String.class)).isEqualTo(trip);
        assertThat(list.read("$.data[0].conversationId", Object.class)).isNull();
        assertThat(list.read("$.data[0].destinationNames", List.class)).isNotEmpty();
        assertThat(list.read("$.data[0].lastMessage.text", String.class)).startsWith("Chào bạn!");
        assertThat(list.read("$.data[0].lastMessageAt", Object.class)).isNotNull();
        DocumentContext empty = history(TOKEN_USER_A, trip, "", 200);
        assertThat(empty.read("$.data.messages", List.class)).isEmpty();
        assertThat(empty.read("$.data.greeting", String.class)).contains("La Cà");
        assertThat(used()).isZero();
        assertThat(count("assistant_conversation")).isZero();

        DocumentContext first = ask(null, trip, "Ngày 1 có gì?");
        awaitReply(first);
        DocumentContext second = ask(null, trip, "Đặt vé máy bay giúp mình");
        awaitReply(second);
        assertThat(second.read("$.data.conversationId", String.class)).isEqualTo(first.read("$.data.conversationId"));
        assertThat(count("assistant_conversation")).isEqualTo(1);
        list = trips(TOKEN_USER_A);
        assertThat(list.read("$.data[0].conversationId", String.class)).isEqualTo(first.read("$.data.conversationId"));
        assertThat(list.read("$.data[0].lastMessage.status", String.class)).isEqualTo("unsupported");

        DocumentContext newest = history(TOKEN_USER_A, trip, "?limit=3", 200);
        assertThat(newest.read("$.data.messages[*].role", List.class)).containsExactly("assistant", "user", "assistant");
        assertThat(newest.read("$.data.hasMore", Boolean.class)).isTrue();
        DocumentContext older = history(TOKEN_USER_A, trip,
                "?limit=3&before=" + newest.read("$.data.messages[0].id", String.class), 200);
        assertThat(older.read("$.data.messages[*].text", List.class)).containsExactly("Ngày 1 có gì?");
        assertThat(older.read("$.data.hasMore", Boolean.class)).isFalse();
        for (String bad : List.of("abc", UUID.randomUUID().toString())) {
            assertThat(history(TOKEN_USER_A, trip, "?before=" + bad, 404).read("$.error.code", String.class))
                    .isEqualTo("ASSISTANT_MESSAGE_NOT_FOUND");
        }
    }

    /** TASK-206 TC-03: giữ quá 2 giờ, vẫn nhắn tiếp được; người khác không thấy; xoá chuyến là mất. */
    @Test
    void task206_tc03_keptPastSession_private_deletedWithTrip() throws Exception {
        String trip = tripWithChoices();
        DocumentContext sent = ask(null, trip, "Ngày 1 có gì?");
        awaitReply(sent);
        jdbc.update("UPDATE assistant_conversation SET last_message_at = now() - interval '30 days'");
        jdbc.update("UPDATE assistant_message SET created_at = now() - interval '30 days'");

        assertThat(maintenance.cleanUp(Instant.now())).isZero();
        awaitReply(sent);
        assertThat(history(TOKEN_USER_A, trip, "", 200).read("$.data.messages", List.class)).hasSize(2);
        awaitReply(ask(sent.read("$.data.conversationId"), null, "Còn ngày 2?"));
        assertThat(history(TOKEN_USER_A, trip, "", 200).read("$.data.messages", List.class)).hasSize(4);

        assertThat(trips(TOKEN_USER_B).read("$.data[*].tripId", List.class)).doesNotContain(trip);
        assertThat(history(TOKEN_USER_B, trip, "", 404).read("$.error.code", String.class)).isEqualTo("TRIP_NOT_FOUND");
        call(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, trip), TOKEN_USER_A), 200);
        assertThat(count("assistant_conversation")).isZero();
        assertThat(trips(TOKEN_USER_A).read("$.data", List.class)).isEmpty();
    }

    /** TASK-206 TC-04: hai thiết bị nhắn câu đầu cùng lúc vẫn chỉ có một cuộc, một câu được nhận. */
    @Test
    void task206_tc04_concurrentFirstMessages_oneConversation() throws Exception {
        String trip = tripWithChoices();
        CountDownLatch release = holdExecutor();
        try {
            List<Integer> statuses = together(5, () -> sendStatus(body(null, trip, "Ngày 1 có gì?")));
            assertThat(statuses).containsOnlyOnce(202).filteredOn(s -> s == 409).hasSize(4);
            assertThat(count("assistant_conversation")).isEqualTo(1);
            assertThat(used()).isEqualTo(1);
        } finally {
            release.countDown();
        }
    }

    /** AC-ATP-33: đề xuất không đổi lịch; {@code days} nguyên văn được {@code PUT …/activities} nhận. */
    @ParameterizedTest
    @ValueSource(strings = {"Ngày 1 bắt đầu muộn hơn", "Ngày 1 đi nhẹ hơn", "Đổi điểm đầu ngày 1", "Thêm ngày 1",
            "Dời ngày 1 sang ngày 2"})
    void tc09_proposal_thenApplyWithExistingPut(String text) throws Exception {
        String trip = tripWithItinerary(a1, a2, b1);
        String before = mvc.perform(ItineraryTestSupport.getItinerary(trip, TOKEN_USER_A)).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        DocumentContext reply = awaitReply(ask(null, trip, text));

        assertThat(reply.read("$.data.status", String.class)).isEqualTo("completed");
        assertThat(reply.read("$.data.proposal.baseVersion", Integer.class)).isEqualTo(1);
        assertThat(reply.read("$.data.proposal.changes", List.class)).isNotEmpty();
        assertThat(reply.read("$.data.proposal.days", List.class)).hasSize(2);
        DocumentContext still = call(ItineraryTestSupport.getItinerary(trip, TOKEN_USER_A), 200);
        assertThat(still.read("$.data.version", Integer.class)).isEqualTo(1);
        assertThat(still.read("$.data.days[*].activities[*].startTime", List.class))
                .isEqualTo(JsonPath.read(before, "$.data.days[*].activities[*].startTime"));

        String days = json.writeValueAsString(reply.read("$.data.proposal.days"));
        DocumentContext saved = call(ItineraryTestSupport.putActivities(trip, TOKEN_USER_A,
                "{\"version\":1,\"days\":" + days + "}"), 200);
        assertThat(saved.read("$.data.version", Integer.class)).isEqualTo(2);
        assertThat(saved.read("$.data.days[*].activities[*].startTime", List.class))
                .isEqualTo(reply.read("$.data.proposal.days[*].activities[*].startTime"));
        assertThat(saved.read("$.data.days[*].activities[*].place.id", List.class))
                .isEqualTo(reply.read("$.data.proposal.days[*].activities[*].placeId"));
    }

    static JsonNode activities(DocumentContext itinerary, ObjectMapper json) {
        ArrayNode days = json.createArrayNode();
        for (JsonNode d : json.valueToTree(itinerary.<Object>read("$.data.days"))) {
            ArrayNode acts = days.addObject().put("date", d.path("date").asText()).putArray("activities");
            for (JsonNode a : d.path("activities")) {
                acts.addObject().put("id", a.path("id").asText()).put("placeId", a.at("/place/id").asText())
                        .put("startTime", a.path("startTime").asText()).put("endTime", a.path("endTime").asText())
                        .put("isPinned", a.path("isPinned").asBoolean())
                        .put("isManuallyEdited", a.path("isManuallyEdited").asBoolean());
            }
        }
        return days;
    }

    static String put(int version, Object days) {
        return "{\"version\":" + version + ",\"days\":" + days + "}";
    }

    /** §3.4 Hoàn tác xoá: ID cũ bị từ chối, bỏ ID thì tạo lại; thiết bị khác đã sửa thì {@code 409}. */
    @Test
    void tc09_undoRemoval_withoutOldId_andConflictFromOtherDevice() throws Exception {
        String trip = tripWithItinerary(a1, a2, b1);
        JsonNode old = activities(call(ItineraryTestSupport.getItinerary(trip, TOKEN_USER_A), 200), json);
        DocumentContext reply = awaitReply(ask(null, trip, "Ngày 1 đi nhẹ hơn"));
        String proposed = json.writeValueAsString(reply.read("$.data.proposal.days"));
        String removed = reply.read("$.data.proposal.changes[0].activityId");
        int applied = call(ItineraryTestSupport.putActivities(trip, TOKEN_USER_A, put(1, proposed)), 200)
                .read("$.data.version");

        call(ItineraryTestSupport.putActivities(trip, TOKEN_USER_A, put(applied, old)), 422);
        for (JsonNode d : old) {
            for (JsonNode a : d.path("activities")) {
                if (removed.equals(a.path("id").asText())) {
                    ((ObjectNode) a).putNull("id");
                }
            }
        }
        DocumentContext undone = call(ItineraryTestSupport.putActivities(trip, TOKEN_USER_A, put(applied, old)), 200);
        assertThat(undone.read("$.data.days[0].activities[*].place.id", List.class)).isEqualTo(List.of(P01, P02));
        assertThat(undone.read("$.data.days[0].activities[1].id", String.class)).isNotEqualTo(removed);

        // Lịch đã đổi sau lần áp dụng: dùng version của lần áp dụng thì không ghi đè
        call(ItineraryTestSupport.putActivities(trip, TOKEN_USER_A, put(applied, old)), 409);
    }

    /** Mở lại đề xuất sau giờ bắt đầu của hoạt động bị chạm. */
    @Test
    void tc09_reopenedProposal_isExpiredAfterStart() throws Exception {
        String trip = tripWithItinerary(a1, a2, b1);
        DocumentContext sent = ask(null, trip, "Ngày 1 bắt đầu muộn hơn");
        DocumentContext reply = awaitReply(sent);
        assertThat(reply.read("$.data.proposal.isExpired", Boolean.class)).isFalse();
        assertThat(Instant.parse(reply.read("$.data.proposal.expiresAt"))).isAfter(Instant.now());

        jdbc.update("UPDATE assistant_message SET proposal = jsonb_set(proposal, '{expiresAt}', to_jsonb(?::text)) "
                + "WHERE proposal IS NOT NULL", Instant.now().minusSeconds(1).toString());

        assertThat(awaitReply(sent).read("$.data.proposal.isExpired", Boolean.class)).isTrue();
    }

    /** Đọc khi còn hạn, tới lúc lưu thì đã quá giờ: máy chủ từ chối dù {@code version} vẫn khớp. */
    @Test
    void tc09_expiresBetweenReadAndSave_rejectedByServer() throws Exception {
        String trip = tripWithItinerary(a1, a2, b1);
        DocumentContext sent = ask(null, trip, "Ngày 1 bắt đầu muộn hơn");
        awaitReply(sent);
        Instant expiresAt = Instant.now().plusSeconds(3).truncatedTo(ChronoUnit.MILLIS);
        jdbc.update("UPDATE assistant_message SET proposal = jsonb_set(proposal, '{expiresAt}', to_jsonb(?::text)) "
                + "WHERE proposal IS NOT NULL", expiresAt.toString());
        DocumentContext read = awaitReply(sent);
        assertThat(read.read("$.data.proposal.isExpired", Boolean.class)).isFalse();
        String body = "{\"version\":1,\"validUntil\":\"" + read.read("$.data.proposal.expiresAt") + "\",\"days\":"
                + json.writeValueAsString(read.read("$.data.proposal.days")) + "}";
        while (Instant.now().isBefore(expiresAt)) {
            Thread.sleep(50);
        }

        DocumentContext rejected = call(ItineraryTestSupport.putActivities(trip, TOKEN_USER_A, body), 409);

        assertThat(rejected.read("$.error.code", String.class)).isEqualTo("ITINERARY_PROPOSAL_EXPIRED");
        DocumentContext still = call(ItineraryTestSupport.getItinerary(trip, TOKEN_USER_A), 200);
        assertThat(still.read("$.data.version", Integer.class)).isEqualTo(1);
        assertThat(still.read("$.data.days[0].activities[0].startTime", String.class)).isEqualTo("09:00");
        String valid = body.replace(expiresAt.toString(), expiresAt.plusSeconds(3600).toString());
        call(ItineraryTestSupport.putActivities(trip, TOKEN_USER_A, valid), 200);
    }

    /** Không rõ ngày: hỏi lại, hoàn lượt; câu sau nêu ngày thì làm được. */
    @Test
    void tc10_dayUnclear_asksAndRefunds() throws Exception {
        String trip = tripWithItinerary(a1, a2, b1);
        DocumentContext sent = ask(null, trip, "Bắt đầu muộn hơn giúp mình");
        DocumentContext reply = awaitReply(sent);
        assertThat(reply.read("$.data.unsupportedReason", String.class)).isEqualTo("day_unclear");
        assertThat(reply.read("$.data.text", String.class)).contains("ngày nào");
        assertThat(used()).isZero();
        assertThat(awaitReply(ask(sent.read("$.data.conversationId"), null, "Ngày 2 bắt đầu muộn hơn"))
                .read("$.data.proposal.changes", List.class)).hasSize(1);
    }

    /** Tin trước gửi AI kèm nơi đã gợi ý và thay đổi đã đề xuất; các nơi đó được giữ trong danh sách. */
    @Test
    void tc08_followUp_seesEarlierSuggestionsAndProposal() throws Exception {
        String trip = tripWithItinerary(a1, a2, b1);
        DocumentContext first = ask(null, trip, "Đà Nẵng có gì chơi?");
        DocumentContext suggested = awaitReply(first);
        DocumentContext changed = awaitReply(ask(first.read("$.data.conversationId"), null, "Ngày 1 bắt đầu muộn hơn"));
        UUID conversation = UUID.fromString(first.read("$.data.conversationId"));

        PastTurns past = PastTurns.of(repository.messagesBefore(conversation, Long.MAX_VALUE, 6), json, places);

        assertThat(past.turns()).hasSize(4);
        String place = suggested.read("$.data.placeSuggestions[0].place.name");
        assertThat(past.turns().get(1).text()).contains("[Đã gợi ý: " + place);
        String moved = changed.read("$.data.proposal.changes[0].before.placeName");
        assertThat(past.turns().get(3).text()).contains("[Đã đề xuất: change_time " + moved).contains("10:00-11:00");
        assertThat(past.shownPlaces()).contains(UUID.fromString(P01), UUID.fromString(P02),
                UUID.fromString(suggested.read("$.data.placeSuggestions[0].place.id")));
    }

    @Test
    void tc10_unsupportedAndFailed_refunded() throws Exception {
        String trip = tripWithItinerary(a1, a2, b1);
        DocumentContext booking = awaitReply(ask(null, trip, "Đặt vé máy bay giúp mình"));
        assertThat(booking.read("$.data.status", String.class)).isEqualTo("unsupported");
        assertThat(booking.read("$.data.unsupportedReason", String.class)).isEqualTo("not_supported");
        assertThat(booking.read("$.data.text", String.class)).contains("lịch trình vẫn giữ nguyên");

        DocumentContext failed = awaitReply(ask(null, null, "lỗi hệ thống"));
        assertThat(failed.read("$.data.status", String.class)).isEqualTo("failed");
        assertThat(failed.read("$.data.text", Object.class)).isNull();

        jdbc.update("UPDATE itinerary_activity SET is_pinned = true WHERE id = ?", a1.id());
        DocumentContext pinned = awaitReply(ask(null, trip, "Ngày 1 bắt đầu muộn hơn"));
        assertThat(pinned.read("$.data.unsupportedReason", String.class)).isEqualTo("pinned");
        assertThat(pinned.read("$.data.proposal", Object.class)).isNull();

        String noItinerary = ItineraryTestSupport.createTrip(mvc, TOKEN_USER_A);
        assertThat(awaitReply(ask(null, noItinerary, "Ngày 1 bắt đầu muộn hơn"))
                .read("$.data.unsupportedReason", String.class)).isEqualTo("no_itinerary");
        assertThat(used()).isZero();
        assertThat(call(authed(get(ApiPaths.ASSISTANT_QUOTA), TOKEN_USER_A), 200)
                .read("$.data.remaining", Integer.class)).isEqualTo(30);
    }

    @Test
    void tc11_quotaExceeded_onlyTodayCounts() throws Exception {
        LocalDate today = AssistantRules.quotaDay(Instant.now());
        jdbc.update("INSERT INTO assistant_quota VALUES (?, ?, 30)", USER_A, today.minusDays(1));
        awaitReply(ask(null, null, "Cuối tuần đi đâu?"));
        jdbc.update("UPDATE assistant_quota SET used = 30 WHERE account_id = ?", USER_A);

        DocumentContext r = call(send(TOKEN_USER_A, UUID.randomUUID().toString(), body(null, null, "Nữa")), 429);

        assertThat(r.read("$.error.code", String.class)).isEqualTo("ASSISTANT_QUOTA_EXCEEDED");
        assertThat(Instant.parse(r.read("$.error.details.resetsAt")))
                .isEqualTo(today.plusDays(1).atStartOfDay(AssistantRules.ZONE).toInstant());
        assertThat(count("assistant_conversation")).isEqualTo(1);
    }

    /** Câu được hoàn lượt vẫn tốn lần gọi; chạm trần thì chặn câu mới dù còn lượt. */
    @Test
    void tc11_callLimit_countsRefundedAndFailedCalls_blocksNewQuestions() throws Exception {
        awaitReply(ask(null, null, "Đặt vé máy bay"));
        int afterUnsupported = calls();
        awaitReply(ask(null, null, "lỗi hệ thống"));
        assertThat(afterUnsupported).isEqualTo(1);
        assertThat(calls()).isGreaterThan(1);
        assertThat(used()).isZero();

        jdbc.update("UPDATE assistant_quota SET calls = 60 WHERE account_id = ?", USER_A);
        DocumentContext r = call(send(TOKEN_USER_A, UUID.randomUUID().toString(), body(null, null, "Nữa")), 429);
        assertThat(r.read("$.error.code", String.class)).isEqualTo("ASSISTANT_QUOTA_EXCEEDED");
        assertThat(call(authed(get(ApiPaths.ASSISTANT_QUOTA), TOKEN_USER_A), 200)
                .read("$.data.remaining", Integer.class)).isZero();
    }

    /** Câu đã nhận rồi mới chạm trần: không gọi AI, hoàn lượt. */
    @Test
    void tc11_callLimitReachedWhileWaiting_failedAndRefunded() {
        UUID reply = pending(Instant.now());
        jdbc.update("UPDATE assistant_quota SET calls = 60 WHERE account_id = ?", USER_A);

        runner.run(reply);

        assertThat(status(reply)).isEqualTo("failed");
        assertThat(calls()).isEqualTo(60);
        assertThat(used()).isZero();
    }

    @Test
    void tc11_concurrentCalls_neverPassTheLimit() throws Exception {
        LocalDate today = AssistantRules.quotaDay(Instant.now());

        List<Integer> taken = together(8, () -> repository.takeCall(USER_A, today, 3) ? 1 : 0);

        assertThat(taken.stream().mapToInt(Integer::intValue).sum()).isEqualTo(3);
        assertThat(calls()).isEqualTo(3);
    }

    int calls() {
        return repository.calls(USER_A, AssistantRules.quotaDay(Instant.now()));
    }

    @Test
    void tc12_replay_invalidBody_foreignOwner() throws Exception {
        String key = UUID.randomUUID().toString();
        String json = body(null, null, "Cuối tuần đi đâu?");
        DocumentContext first = call(send(TOKEN_USER_A, key, json), 202);
        DocumentContext again = call(send(TOKEN_USER_A, key, json), 202);
        assertThat(again.read("$.data.reply.id", String.class)).isEqualTo(first.read("$.data.reply.id"));
        assertThat(count("assistant_conversation")).isEqualTo(1);
        awaitReply(first);
        assertThat(used()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM idempotency_key k WHERE k::text LIKE '%Cuối tuần%'",
                Integer.class)).isZero();

        String conversation = first.read("$.data.conversationId");
        for (String bad : List.of("{}", body(null, null, "   "), body(null, null, "a".repeat(1001)),
                "{\"text\":5}", "{\"text\":\"a\",\"tripId\":5}", body(conversation, UUID.randomUUID(), "a"))) {
            call(send(TOKEN_USER_A, UUID.randomUUID().toString(), bad), 422);
        }
        call(send(TOKEN_USER_B, UUID.randomUUID().toString(), body(conversation, null, "a")), 404);
        String message = first.read("$.data.reply.id");
        assertThat(call(authed(get(ApiPaths.ASSISTANT_MESSAGE, message), TOKEN_USER_B), 404)
                .read("$.error.code", String.class)).isEqualTo("ASSISTANT_MESSAGE_NOT_FOUND");
        String trip = ItineraryTestSupport.createTrip(mvc, TOKEN_USER_A);
        assertThat(call(send(TOKEN_USER_B, UUID.randomUUID().toString(), body(null, trip, "a")), 404)
                .read("$.error.code", String.class)).isEqualTo("TRIP_NOT_FOUND");
        assertThat(count("assistant_conversation")).isEqualTo(1);
        assertThat(used()).isEqualTo(1);
    }

    /** Chiếm hết thread của La Cà để mọi trả lời đứng ở {@code pending}. */
    CountDownLatch holdExecutor() throws InterruptedException {
        CountDownLatch release = new CountDownLatch(1);
        for (int i = 0; i < executor.getMaxPoolSize(); i++) {
            executor.execute(() -> {
                try {
                    release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        // Việc giữ chỗ có thể còn trong hàng đợi khi thread đã tạo từ trước: chờ mọi thread nhận việc, hàng đợi trống
        for (int i = 0; i < 400 && (executor.getActiveCount() < executor.getMaxPoolSize()
                || !executor.getThreadPoolExecutor().getQueue().isEmpty()); i++) {
            Thread.sleep(10);
        }
        return release;
    }

    List<Integer> together(int n, Callable<Integer> work) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                futures.add(pool.submit(() -> {
                    go.await();
                    return work.call();
                }));
            }
            go.countDown();
            List<Integer> out = new ArrayList<>();
            for (Future<Integer> f : futures) {
                out.add(f.get(20, TimeUnit.SECONDS));
            }
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    int sendStatus(String json) throws Exception {
        return mvc.perform(send(TOKEN_USER_A, UUID.randomUUID().toString(), json)).andReturn().getResponse()
                .getStatus();
    }

    @Test
    void tc13_concurrentQuestions_oneConversation_onlyOneAccepted() throws Exception {
        DocumentContext first = ask(null, null, "Cuối tuần đi đâu?");
        awaitReply(first);
        String json = body(first.read("$.data.conversationId"), null, "Nữa đi");
        CountDownLatch release = holdExecutor();
        try {
            List<Integer> statuses = together(5, () -> sendStatus(json));

            assertThat(statuses).containsOnlyOnce(202).filteredOn(s -> s == 409).hasSize(4);
            assertThat(used()).isEqualTo(2);
        } finally {
            release.countDown();
        }
    }

    @Test
    void tc13_concurrentQuestions_oneTurnLeft_onlyOneAccepted() throws Exception {
        jdbc.update("INSERT INTO assistant_quota VALUES (?, ?, 29)", USER_A, AssistantRules.quotaDay(Instant.now()));
        CountDownLatch release = holdExecutor();
        try {
            List<Integer> statuses = together(5, () -> sendStatus(body(null, null, "Đi đâu?")));

            assertThat(statuses).containsOnlyOnce(202).filteredOn(s -> s == 429).hasSize(4);
            assertThat(used()).isEqualTo(30);
            assertThat(count("assistant_conversation")).isEqualTo(1);
        } finally {
            release.countDown();
        }
    }

    @Test
    void tc14_processDied_sweptOnce_refundedOnce() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UUID stale = pending(now.minusSeconds(61));
        UUID fresh = pending(now.minusSeconds(30));

        assertThat(maintenance.sweep(now)).isEqualTo(1);
        assertThat(maintenance.sweep(now)).isZero();
        assertThat(status(stale)).isEqualTo("failed");
        assertThat(status(fresh)).isEqualTo("pending");
        assertThat(used()).isEqualTo(1);

        maintenance.recover();
        assertThat(status(fresh)).isEqualTo("failed");
        assertThat(used()).isZero();
    }

    static ReplyContent answer() {
        return new ReplyContent(null, "Đi Đà Nẵng nhé.", List.of(), null);
    }

    /** Quét quá hạn commit trước, kết quả AI về sau. */
    @Test
    void tc14_lateResultAfterSweep_dropped() throws Exception {
        UUID reply = pending(Instant.now().minusSeconds(61));

        overlap(() -> {
            LocalDate day = repository.finish(reply, "failed", null, null, null, null, null, Instant.now()).orElseThrow();
            repository.refund(USER_A, day);
        }, () -> runner.complete(reply, answer()));

        assertThat(status(reply)).isEqualTo("failed");
        assertThat(used()).isZero();
    }

    /** Kết quả AI commit trước, quét quá hạn đang chờ khoá. */
    @Test
    void tc14_sweepWhileResultIsBeingSaved_resultWins_notRefunded() throws Exception {
        UUID reply = pending(Instant.now().minusSeconds(61));

        overlap(() -> repository.finish(reply, "completed", null, "Đi Đà Nẵng nhé.", "[]", null, null, Instant.now()),
                () -> runner.fail(reply));

        assertThat(status(reply)).isEqualTo("completed");
        assertThat(used()).isEqualTo(1);
    }

    /** {@code second} chạy khi giao dịch của {@code first} đã ghi mà chưa commit. */
    void overlap(Runnable first, Runnable second) throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> waiting = tx.execute(s -> {
                first.run();
                Future<?> f = pool.submit(second);
                try {
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                assertThat(f.isDone()).isFalse();
                return f;
            });
            waiting.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    /** Không còn đủ giờ cho một lần gọi ⇒ không gọi AI. */
    @Test
    void tc14_waitedTooLongInQueue_failedWithoutCallingAi() {
        UUID reply = pending(Instant.now().minusSeconds(40));

        runner.run(reply);

        assertThat(status(reply)).isEqualTo("failed");
        assertThat(used()).isZero();
    }

    @Test
    void tc15_savingResultFails_failedAndRefunded() {
        UUID reply = pending(Instant.now());
        jdbc.execute("ALTER TABLE assistant_message ADD CONSTRAINT tmp_no_answer "
                + "CHECK (role = 'user' OR status <> 'completed') NOT VALID");
        try {
            runner.run(reply);
        } finally {
            jdbc.execute("ALTER TABLE assistant_message DROP CONSTRAINT tmp_no_answer");
        }

        assertThat(status(reply)).isEqualTo("failed");
        assertThat(used()).isZero();
    }

    @Test
    void tc15_queueFull_failedAndRefunded() throws Exception {
        CountDownLatch release = holdExecutor();
        try {
            for (int i = 0; i < 20; i++) {
                executor.execute(() -> { });
            }
            // Nhiều câu cùng bị từ chối: không được giữ hết kết nối CSDL rồi chờ nhau
            assertThat(together(12, () -> sendStatus(body(null, null, "Đi đâu?")))).containsOnly(202);
            DocumentContext sent = ask(null, null, "Đi đâu?");
            assertThat(awaitReply(sent).read("$.data.status", String.class)).isEqualTo("failed");
            for (int i = 0; i < 200 && used() > 0; i++) {
                Thread.sleep(25);
            }
            assertThat(used()).isZero();
        } finally {
            release.countDown();
        }
    }

    /** Im 2 giờ là hết phiên: không hỏi tiếp, không đọc được, rồi bị xoá hẳn; lượt không trả lại. */
    @Test
    void tc16_idleSession_hiddenThenPurged() throws Exception {
        DocumentContext old = ask(null, null, "Cuối tuần đi đâu?");
        awaitReply(old);
        String conversation = old.read("$.data.conversationId");
        assertThat(maintenance.cleanUp(Instant.now())).isZero();
        jdbc.update("UPDATE assistant_conversation SET last_message_at = now() - interval '119 minutes'");
        awaitReply(old);
        jdbc.update("UPDATE assistant_conversation SET last_message_at = now() - interval '121 minutes'");
        awaitReply(ask(null, null, "Đi biển ở đâu?"));

        call(send(TOKEN_USER_A, UUID.randomUUID().toString(), body(conversation, null, "Còn nữa không?")), 404);
        call(authed(get(ApiPaths.ASSISTANT_MESSAGE, old.<String>read("$.data.reply.id")), TOKEN_USER_A), 404);
        assertThat(maintenance.cleanUp(Instant.now())).isEqualTo(1);
        assertThat(count("assistant_conversation")).isEqualTo(1);
        assertThat(count("assistant_message")).isEqualTo(2);
        assertThat(used()).isEqualTo(2);
    }

    @Test
    void tc16_deleteTripAndAccount_removeConversations() throws Exception {
        String trip = ItineraryTestSupport.createTrip(mvc, TOKEN_USER_A);
        awaitReply(ask(null, trip, "Ăn gì?"));
        awaitReply(ask(null, null, "Đi đâu?"));
        call(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, trip), TOKEN_USER_A), 200);
        assertThat(count("assistant_conversation")).isEqualTo(1);

        call(authed(post(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}}"), 201);
        call(send(TOKEN_GOOGLE_NEW, UUID.randomUUID().toString(), body(null, null, "Đi đâu?")), 202);
        assertThat(count("assistant_conversation")).isEqualTo(2);
        call(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW), 200);
        assertThat(count("assistant_conversation")).isEqualTo(1);
        assertThat(count("assistant_quota")).isEqualTo(1);
    }

    /**
     * TASK-162 TC-21: giờ đi 15:00, chuyến 2 ngày. Tắt cờ thì ngày 1 chỉ có bữa tối nên không hỏi lại bữa; bật cờ thì có cả
     * trưa và tối nên hỏi lại.
     */
    @Test
    void task162_tc21_changeDiningOfFirstDay_mealUnclearOnlyWhenFlagOn() throws Exception {
        String trip = ItineraryTestSupport.createTrip(mvc, TOKEN_USER_A);
        call(ItineraryTestSupport.patchTrip(trip, TOKEN_USER_A, "{\"version\":1,\"departureTime\":\"15:00\"}"), 200);
        UUID job = ItineraryTestSupport.insertJob(jdbc, trip, "succeeded");
        UUID option = ItineraryTestSupport.insertOption(jdbc, job, 1, "valid",
                List.of(Act.of(1, P01, "16:00", "17:00"), b1), List.of(), LODGING_8, DINING_9);
        call(ItineraryTestSupport.select(trip, TOKEN_USER_A, UUID.randomUUID().toString(), job, option), 201);

        DocumentContext off = awaitReply(ask(null, trip, "Đổi quán ăn ngày 1"));
        DocumentContext on;
        runner.setDaySpread(true);
        try {
            on = awaitReply(ask(null, trip, "Đổi quán ăn ngày 1"));
        } finally {
            runner.setDaySpread(false);
        }

        assertThat(off.read("$.data.unsupportedReason", String.class)).isNotEqualTo("meal_unclear");
        assertThat(on.read("$.data.status", String.class)).isEqualTo("unsupported");
        assertThat(on.read("$.data.unsupportedReason", String.class)).isEqualTo("meal_unclear");
    }

    static OffsetDateTime firstDayAt(String time) {
        return ItineraryTestSupport.start().atTime(LocalTime.parse(time)).atOffset(ZoneOffset.ofHours(7));
    }

    void daySpread(boolean on) {
        runner.setDaySpread(on);
        itineraries.setDaySpread(on);
    }

    /** TASK-163 TC-09: lịch tạo 15:00 ngày đi chỉ có bữa tối ở ngày 1 ⇒ nhờ đổi quán không nêu bữa thì không hỏi lại. */
    @Test
    void task163_tc09_generatedOnFirstDay_mealNotAskedAgain() throws Exception {
        String trip = tripWithChoices();
        jdbc.update("UPDATE plan_job SET started_at = ?, finished_at = ? WHERE trip_id = ?", firstDayAt("15:00"),
                firstDayAt("15:01"), UUID.fromString(trip));
        jdbc.update("UPDATE itinerary SET selected_at = ? WHERE trip_id = ?", firstDayAt("15:05"),
                UUID.fromString(trip));

        DocumentContext reply;
        daySpread(true);
        try {
            reply = awaitReply(ask(null, trip, "Đổi quán ăn ngày 1"));
        } finally {
            daySpread(false);
        }

        assertThat(reply.read("$.data.status", String.class)).isEqualTo("completed");
        assertThat(reply.read("$.data.proposal.changes[0].kind", String.class)).isEqualTo("change_dining");
        assertThat(reply.read("$.data.proposal.changes[0].meal", String.class)).isEqualTo("dinner");
    }

    /** Lịch 1 hoặc 3 ngày; hoạt động của {@code Act} ngày 2 nằm ở ngày cuối. */
    String tripOfDays(int days, String departure, String comeback, Act... acts) throws Exception {
        String trip = ItineraryTestSupport.createTrip(mvc, TOKEN_USER_A);
        call(ItineraryTestSupport.patchTrip(trip, TOKEN_USER_A, "{\"version\":1,\"endDate\":\""
                + ItineraryTestSupport.start().plusDays(days - 1L) + "\",\"departureTime\":" + quoted(departure)
                + ",\"returnTime\":" + quoted(comeback) + "}"), 200);
        UUID job = ItineraryTestSupport.insertJob(jdbc, trip, "succeeded");
        UUID option = ItineraryTestSupport.insertOption(jdbc, job, 1, "valid", List.of(acts));
        ObjectNode snapshot = (ObjectNode) json.readTree(jdbc.queryForObject(
                "SELECT snapshot::text FROM plan_option WHERE id = ?", String.class, option));
        ArrayNode stored = (ArrayNode) snapshot.path("days");
        if (days == 1) {
            stored.remove(1);
        } else {
            ObjectNode last = stored.get(1).deepCopy();
            ((ObjectNode) stored.get(1)).putArray("activities");
            stored.add(last.put("dayIndex", 3).put("date", ItineraryTestSupport.start().plusDays(2).toString()));
        }
        snapshot.put("calendarDays", days);
        jdbc.update("UPDATE plan_option SET snapshot = ?::jsonb WHERE id = ?", snapshot.toString(), option);
        call(ItineraryTestSupport.select(trip, TOKEN_USER_A, UUID.randomUUID().toString(), job, option), 201);
        return trip;
    }

    /** Nhờ La Cà dời hoạt động đầu của ngày {@code day} tới {@code start}, giữ thời lượng; {@code now} null là giờ thật. */
    DocumentContext askToMove(String trip, int day, String start, boolean flag, OffsetDateTime now) throws Exception {
        AssistantModel mover = r -> new AssistantModel.Reply(AssistantModel.Outcome.CHANGE, "", List.of(),
                List.of(new AssistantModel.Change(AssistantModel.Operation.SET_TIME, r.trip().days().get(day - 1)
                        .activities().get(0).id(), null, null, LocalTime.parse(start), null)));
        Clock used = now == null ? clock : Clock.fixed(now.toInstant(), ZoneOffset.UTC);
        daySpread(flag);
        ReflectionTestUtils.setField(runner, "model", mover);
        ReflectionTestUtils.setField(runner, "clock", used);
        ReflectionTestUtils.setField(assistant, "clock", used);
        try {
            return awaitReply(ask(null, trip, "Dời nơi đầu tiên của ngày " + day + " tới " + start));
        } finally {
            daySpread(false);
            ReflectionTestUtils.setField(runner, "model", model);
            ReflectionTestUtils.setField(runner, "clock", clock);
            ReflectionTestUtils.setField(assistant, "clock", clock);
        }
    }

    static void assertRefused(DocumentContext reply, String reason) {
        assertThat(reply.read("$.data.status", String.class)).isEqualTo("unsupported");
        assertThat(reply.read("$.data.unsupportedReason", String.class)).isEqualTo(reason);
        assertThat(reply.read("$.data.proposal", Object.class)).isNull();
    }

    /** TASK-163 TC-12, TC-13: chuyến 3 ngày, giờ đi 13:00, dời một nơi ngày 1 tới 9:00 ⇒ chỉ nhận khi bật cờ. */
    @Test
    void task163_tc12_tc13_moveBeforeDeparture_multiDayTrip() throws Exception {
        String trip = tripOfDays(3, "13:00", null, Act.of(1, P01, "14:00", "15:00"));

        DocumentContext on = askToMove(trip, 1, "09:00", true, null);
        assertThat(on.read("$.data.status", String.class)).isEqualTo("completed");
        assertThat(on.read("$.data.proposal.changes[0].after.startTime", String.class)).isEqualTo("09:00");

        assertRefused(askToMove(trip, 1, "09:00", false, null), "no_valid_schedule");
        DocumentContext still = call(ItineraryTestSupport.getItinerary(trip, TOKEN_USER_A), 200);
        assertThat(still.read("$.data.version", Integer.class)).isEqualTo(1);
        assertThat(still.read("$.data.days[0].activities[0].startTime", String.class)).isEqualTo("14:00");
    }

    /** Dữ liệu chuyến gửi AI khi hỏi về ngày 1. */
    AssistantModel.Trip sentTrip(String trip, boolean flag) throws Exception {
        AtomicReference<AssistantModel.Trip> sent = new AtomicReference<>();
        AssistantModel recorder = r -> {
            sent.set(r.trip());
            return new AssistantModel.Reply(AssistantModel.Outcome.ANSWER, "Mình xem rồi nhé.", List.of(), List.of());
        };
        daySpread(flag);
        ReflectionTestUtils.setField(runner, "model", recorder);
        try {
            awaitReply(ask(null, trip, "Ngày 1 có gì?"));
        } finally {
            daySpread(false);
            ReflectionTestUtils.setField(runner, "model", model);
        }
        return sent.get();
    }

    /** TASK-178 TC-01, TC-02: chuyến 3 ngày, giờ đi 13:00 ⇒ bật cờ thì ngày đầu không bị chặn, vẫn gửi giờ đi. */
    @Test
    void task178_tc01_tc02_multiDayTrip_earliestStartOnlyWhenFlagOff() throws Exception {
        String trip = tripOfDays(3, "13:00", null, Act.of(1, P01, "14:00", "15:00"));

        AssistantModel.Trip on = sentTrip(trip, true);
        AssistantModel.Trip off = sentTrip(trip, false);

        assertThat(on.departureTime()).isEqualTo(LocalTime.of(13, 0));
        assertThat(on.earliestStart()).isNull();
        assertThat(off.departureTime()).isEqualTo(LocalTime.of(13, 0));
        assertThat(off.earliestStart()).isEqualTo(LocalTime.of(13, 0));
    }

    /** TASK-178 TC-03: chuyến trong ngày ⇒ giờ đi vẫn chặn, dù bật hay tắt cờ. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void task178_tc03_dayTrip_earliestStartIsDeparture(boolean flag) throws Exception {
        String trip = tripOfDays(1, "13:00", null, Act.of(1, P01, "14:00", "15:00"));

        assertThat(sentTrip(trip, flag).earliestStart()).isEqualTo(LocalTime.of(13, 0));
    }

    /** TASK-163 TC-14: chuyến trong ngày ⇒ vẫn từ chối trước giờ đi, dù bật hay tắt cờ. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void task163_tc14_moveBeforeDeparture_dayTrip_refused(boolean flag) throws Exception {
        String trip = tripOfDays(1, "13:00", null, Act.of(1, P01, "14:00", "15:00"));

        assertRefused(askToMove(trip, 1, "09:00", flag, null), "no_valid_schedule");
    }

    /** TASK-163 TC-15: ngày 1 là hôm nay, bây giờ 10:07, dời tới 9:00 ⇒ đã qua. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void task163_tc15_moveToPassedTime_pastDay(boolean flag) throws Exception {
        String trip = tripOfDays(3, "18:00", null, Act.of(1, P02, "19:00", "20:00"));

        assertRefused(askToMove(trip, 1, "09:00", flag, firstDayAt("10:07")), "past_day");
    }

    /** TASK-163 TC-16: giờ về 15:00, nơi ngày cuối dời để xong 16:00 ⇒ vẫn từ chối khi bật cờ. */
    @Test
    void task163_tc16_lastDayAfterReturn_refused() throws Exception {
        String trip = tripOfDays(3, null, "15:00", Act.of(2, P01, "09:00", "10:00"));

        assertRefused(askToMove(trip, 3, "15:00", true, null), "no_valid_schedule");
    }

    static final String OWN_NAME = "Nhà cô Ba";
    static final String OWN_LABEL = "Nơi tự thêm";
    static final List<String> OWN_DATA = List.of(OWN_NAME, "12 Trần Phú", "16.0471234", "108.2067891");

    /** Ngày 1: P01 09–10, "Nhà cô Ba" 18:00–19:30 đang cố định; ngày 2: P04. Chưa có API thêm nên ghi thẳng vào bảng. */
    String tripWithOwnPlace() throws Exception {
        String trip = ItineraryTestSupport.createTrip(mvc, TOKEN_USER_A);
        UUID own = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary_custom_place (id, trip_id, destination_id, origin, kind, name, address, lat, "
                        + "lng, created_at) VALUES (?, ?, ?, 'user_pinned', 'attraction', ?, ?, ?::float8, ?::float8, now())",
                own, UUID.fromString(trip), UUID.fromString(DA_NANG), OWN_DATA.get(0), OWN_DATA.get(1),
                OWN_DATA.get(2), OWN_DATA.get(3));
        UUID job = ItineraryTestSupport.insertJob(jdbc, trip, "succeeded");
        UUID option = ItineraryTestSupport.insertOption(jdbc, job, 1, "valid",
                List.of(a1, Act.of(1, own.toString(), "18:00", "19:30"), b1));
        call(ItineraryTestSupport.select(trip, TOKEN_USER_A, UUID.randomUUID().toString(), job, option), 201);
        assertThat(jdbc.update("UPDATE itinerary_activity SET is_pinned = true WHERE place_id = ?", own)).isEqualTo(1);
        return trip;
    }

    /** Hỏi một câu với AI giả {@code answer}; trả lời và dữ liệu đã gửi AI. */
    record Exchange(DocumentContext sent, DocumentContext reply, AssistantModel.Request request) {
    }

    Exchange exchange(Object conversation, Object trip, String text,
                      Function<AssistantModel.Request, AssistantModel.Reply> answer) throws Exception {
        AtomicReference<AssistantModel.Request> seen = new AtomicReference<>();
        AssistantModel recorder = r -> {
            seen.set(r);
            return answer.apply(r);
        };
        ReflectionTestUtils.setField(runner, "model", recorder);
        try {
            DocumentContext sent = ask(conversation, trip, text);
            return new Exchange(sent, awaitReply(sent), seen.get());
        } finally {
            ReflectionTestUtils.setField(runner, "model", model);
        }
    }

    static AssistantModel.Reply answered(AssistantModel.Request r) {
        return new AssistantModel.Reply(AssistantModel.Outcome.ANSWER, "Mình xem rồi nhé.", List.of(), List.of());
    }

    static AssistantModel.Activity activityNamed(AssistantModel.Request r, String name) {
        return r.trip().days().get(0).activities().stream().filter(a -> a.name().equals(name)).findFirst()
                .orElseThrow();
    }

    /** TASK-171 TC-01: AI chỉ biết nhãn và khoảng giờ; nhật ký không có dữ liệu của nơi tự thêm. */
    @Test
    void task171_tc01_ownPlace_onlyLabelAndTimeSent_nothingLogged() throws Exception {
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        Logger app = (Logger) LoggerFactory.getLogger("com.aitravelplanner");
        Level before = app.getLevel();
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        root.addAppender(logs);
        app.setLevel(Level.DEBUG);
        Exchange e;
        try {
            e = exchange(null, tripWithOwnPlace(), "Ngày 1 có gì?", AssistantIT::answered);
            awaitIdle();
        } finally {
            root.detachAppender(logs);
            app.setLevel(before);
        }

        assertThat(e.reply().read("$.data.status", String.class)).isEqualTo("completed");
        AssistantModel.Activity own = activityNamed(e.request(), OWN_LABEL);
        assertThat(own.startTime()).isEqualTo(LocalTime.of(18, 0));
        assertThat(own.endTime()).isEqualTo(LocalTime.of(19, 30));
        assertThat(own.isPinned()).isTrue();
        assertThat(e.request().trip().days().get(0).activities()).hasSize(2);
        assertThat(json.writeValueAsString(e.request())).doesNotContain(OWN_DATA);
        assertThat(logs.list).isNotEmpty();
        for (ILoggingEvent event : List.copyOf(logs.list)) {
            String line = event.getFormattedMessage() + (event.getThrowableProxy() == null ? ""
                    : ThrowableProxyUtil.asString(event.getThrowableProxy()));
            assertThat(line).doesNotContain(OWN_DATA);
        }
    }

    void awaitIdle() throws Exception {
        for (int i = 0; i < 200 && executor.getActiveCount() > 0; i++) {
            Thread.sleep(25);
        }
    }

    /** TASK-171 TC-02: nhờ bỏ nơi tự thêm, gọi bằng tên ⇒ vẫn nhận ra ngày, không làm, không nhắc tên, hoàn lượt. */
    @Test
    void task171_tc02_removeOwnPlace_notSupported_refunded() throws Exception {
        String trip = tripWithOwnPlace();

        Exchange e = exchange(null, trip, "Bỏ Nhà cô Ba giúp mình", r -> new AssistantModel.Reply(
                AssistantModel.Outcome.CHANGE, "", List.of(), List.of(new AssistantModel.Change(
                        AssistantModel.Operation.REMOVE, activityNamed(r, OWN_LABEL).id(), null, null, null, null))));

        assertRefused(e.reply(), "not_supported");
        assertThat(e.reply().read("$.data.text", String.class)).doesNotContain(OWN_NAME);
        assertThat(json.writeValueAsString(e.request().trip())).doesNotContain(OWN_DATA);
        assertThat(used()).isZero();
        assertThat(call(ItineraryTestSupport.getItinerary(trip, TOKEN_USER_A), 200)
                .read("$.data.version", Integer.class)).isEqualTo(1);
    }

    /** TASK-171 TC-03: lượt trước đề xuất dời nơi có sẵn cùng ngày ⇒ phần hội thoại cũ không có tên nơi tự thêm. */
    @Test
    void task171_tc03_followUp_historyWithoutOwnPlace() throws Exception {
        Exchange first = exchange(null, tripWithOwnPlace(), "Ngày 1 bắt đầu muộn hơn", r -> new AssistantModel.Reply(
                AssistantModel.Outcome.CHANGE, "", List.of(), List.of(new AssistantModel.Change(
                        AssistantModel.Operation.SET_TIME, r.trip().days().get(0).activities().get(0).id(), null, null,
                        LocalTime.of(10, 0), null))));
        assertThat(first.reply().read("$.data.proposal.changes[0].kind", String.class)).isEqualTo("change_time");
        assertThat(first.reply().read("$.data.proposal.days[0].activities", List.class)).hasSize(2);

        Exchange next = exchange(first.sent().read("$.data.conversationId"), null, "Muộn hơn nữa thì sao?",
                AssistantIT::answered);

        assertThat(next.request().history()).hasSize(2);
        assertThat(next.request().history().get(1).text()).contains("[Đã đề xuất: change_time");
        assertThat(json.writeValueAsString(next.request())).doesNotContain(OWN_DATA);
    }
}
