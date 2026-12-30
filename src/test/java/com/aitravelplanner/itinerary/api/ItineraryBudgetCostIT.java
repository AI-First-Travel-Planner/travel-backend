package com.aitravelplanner.itinerary.api;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.aitravelplanner.assistant.application.ReplyRunner;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.integrations.ai.AssistantModel;
import com.aitravelplanner.integrations.ai.AssistantModel.Change;
import com.aitravelplanner.integrations.ai.AssistantModel.Operation;
import com.aitravelplanner.integrations.ai.PlannerModel;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.planner.application.PlanPipeline;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P04;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.patchTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.putActivities;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** TASK-192 §10, TC-03 đến TC-07; TASK-189 TC-08, TASK-191 TC-11: dữ liệu không được gửi đi. */
@WebLayerTest
class ItineraryBudgetCostIT {

    private static final String TICKETS = "$.data.costEstimate.categories[?(@.category == 'attraction_tickets')]";
    private static final String TOTAL = "$.data.costEstimate.totalVnd";
    private static final String NOTE = "GHICHURIENG";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ObjectMapper json;

    @Autowired
    ReplyRunner runner;

    @Autowired
    AssistantModel model;

    @Autowired
    PlanPipeline pipeline;

    @Autowired
    PlannerModel plannerModel;

    @BeforeEach
    @AfterEach
    void reset() {
        ReflectionTestUtils.setField(runner, "model", model);
        ReflectionTestUtils.setField(pipeline, "model", plannerModel);
        jdbc.update("DELETE FROM community_trip_copy");
        jdbc.update("DELETE FROM community_shared_trip");
        TestData.reset(jdbc);
    }

    private record Saved(String tripId, Act a, Act b) {
    }

    // TC-03
    @Test
    void budget_notMultiplied_clearedGoesBackToTicket() throws Exception {
        Saved s = saved();
        ok(patchTrip(s.tripId(), TOKEN_USER_A, "{\"version\":1,\"travelerCount\":3}"));

        assertThat(tickets(ok(budget(s, 1, "450000")))).isEqualTo(450_000 + 50_000 * 3);
        ok(patchTrip(s.tripId(), TOKEN_USER_A, "{\"version\":2,\"travelerCount\":4}"));
        assertThat(tickets(ok(getItinerary(s.tripId(), TOKEN_USER_A)))).isEqualTo(450_000 + 50_000 * 4);
        assertThat(tickets(ok(budget(s, 2, "null")))).isEqualTo((120_000 + 50_000) * 4);
    }

    // TC-04
    @Test
    void largestBudget_noOverflow() throws Exception {
        DocumentContext r = ok(budget(saved(), 1, "10000000000"));

        long total = r.read(TOTAL, Long.class);
        assertThat(total).isGreaterThan(10_000_000_000L);
        assertThat(r.read("$.data.costEstimate.isOverBudget", Boolean.class)).isTrue();
        assertThat(r.read("$.data.costEstimate.overBudgetVnd", Long.class)).isEqualTo(total - 9_000_000);
    }

    // TC-05
    @Test
    void assistantPreview_equalsAppliedTotal() throws Exception {
        for (Operation operation : List.of(Operation.REPLACE_PLACE, Operation.REMOVE, Operation.ADD)) {
            Saved s = saved();
            ok(budget(s, 1, "450000"));

            DocumentContext reply = ask(s, new AtomicReference<>(), switch (operation) {
                case REPLACE_PLACE -> new Change(operation, s.a().id(), UUID.fromString(P04), null, null, null);
                case REMOVE -> new Change(operation, s.a().id(), null, null, null, null);
                default -> new Change(operation, null, UUID.fromString(P04), 1, LocalTime.of(15, 0),
                        LocalTime.of(16, 0));
            });

            assertThat(reply.<Object>read("$.data.proposal")).as(operation + " " + reply.jsonString()).isNotNull();
            DocumentContext applied = ok(putActivities(s.tripId(), TOKEN_USER_A, "{\"version\":2,\"days\":"
                    + json.writeValueAsString(reply.read("$.data.proposal.days")) + "}"));
            assertThat(applied.read(TOTAL, Long.class)).as(operation.name())
                    .isEqualTo(reply.read("$.data.proposal.cost.afterVnd", Long.class));
        }
    }

    // TC-06; TASK-189 TC-08 và TASK-191 TC-11: AI không nhận ghi chú, ngân sách, nơi dự phòng
    @Test
    void assistantReplacesWithUnpricedPlace_differenceIsZero_extrasNotSent() throws Exception {
        Saved s = saved();
        ok(patchA(s, "{\"version\":1,\"note\":\"" + NOTE + "\",\"budgetVnd\":451237,\"backupPlaceId\":\"" + P02
                + "\"}"));
        AtomicReference<AssistantModel.Request> sent = new AtomicReference<>();

        DocumentContext reply = ask(s, sent, new Change(Operation.REPLACE_PLACE, s.a().id(), UUID.fromString(P04), null,
                null, null));

        assertThat(reply.read("$.data.proposal.cost.differenceVnd", Long.class)).as(reply.jsonString()).isZero();
        assertThat(json.writeValueAsString(sent.get())).doesNotContain(NOTE, "451237");
        assertThat(json.writeValueAsString(sent.get().trip())).doesNotContain(P02, "backup");
    }

    // TASK-189 TC-08: tạo lại lịch
    @Test
    void regenerate_extrasNotSentToPlanner_noteNotLogged() throws Exception {
        Saved s = saved();
        AtomicReference<PlannerModel.PlannerRequest> sent = new AtomicReference<>();
        ReflectionTestUtils.setField(pipeline, "model", (PlannerModel) request -> {
            sent.set(request);
            return plannerModel.plan(request);
        });
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        root.addAppender(logs);
        try {
            ok(patchA(s, "{\"version\":1,\"isPinned\":true,\"note\":\"" + NOTE + "\",\"budgetVnd\":451237,"
                    + "\"backupPlaceId\":\"" + P04 + "\"}"));
            finishRegenerate(s);
        } finally {
            root.detachAppender(logs);
        }

        assertThat(sent.get().retained()).extracting(r -> r.placeId().toString()).contains(P01);
        assertThat(json.writeValueAsString(sent.get())).doesNotContain(NOTE, "451237", "backup");
        assertThat(json.writeValueAsString(sent.get().retained())).doesNotContain(P04);
        assertThat(List.copyOf(logs.list)).isNotEmpty().noneMatch(e -> e.getFormattedMessage().contains(NOTE));
    }

    // TC-07; TASK-189 TC-08 và TASK-191 TC-11: chuyến chia sẻ, chuyến chép
    @Test
    void sharedTrip_totalIncludesBudget_extrasStayPrivate() throws Exception {
        Saved s = saved();
        long total = ok(patchA(s, "{\"version\":1,\"note\":\"" + NOTE + "\",\"budgetVnd\":451237,\"backupPlaceId\":\""
                + P04 + "\"}")).read(TOTAL, Long.class);
        DocumentContext shared = ok(authed(put(ApiPaths.COMMUNITY_TRIP_SHARE, s.tripId()), TOKEN_USER_A)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"level\":\"public\",\"showDates\":true,\"showCost\":true}"));
        String id = shared.read("$.data.sharedTripId");

        DocumentContext view = ok(authed(get(ApiPaths.COMMUNITY_SHARED_TRIP, id), TOKEN_USER_B));

        assertThat(view.read(TOTAL, Long.class)).isEqualTo(total);
        assertThat(view.jsonString()).doesNotContain(NOTE, "451237", P04, "backup");

        MockHttpServletResponse copied = send(authed(post(ApiPaths.COMMUNITY_SHARED_TRIP_COPIES, id), TOKEN_USER_B)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"startDate\":\"" + ItineraryTestSupport.start() + "\",\"budgetVnd\":8000000}"));
        assertThat(copied.getStatus()).as(copied.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(201);
        String copyId = JsonPath.read(copied.getContentAsString(StandardCharsets.UTF_8), "$.data.tripId");
        assertThat(ok(getItinerary(copyId, TOKEN_USER_B)).jsonString()).doesNotContain(NOTE, "451237", P04);
    }

    /** Ngày 1: P01 (vé 120.000), P02 (vé 50.000); 2 người, ngân sách chuyến 9.000.000. P04 chưa có giá. */
    private Saved saved() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        Act a = Act.of(1, P01, "09:00", "10:00");
        Act b = Act.of(1, P02, "13:00", "14:00");
        UUID option = insertOption(jdbc, job, 1, "valid", List.of(a, b));
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, option)).getStatus())
                .isEqualTo(201);
        return new Saved(tripId, a, b);
    }

    /** Tạo lại lịch, chờ job dừng. Số phương án ra được không thuộc ca thử này. */
    private void finishRegenerate(Saved s) throws Exception {
        MockHttpServletResponse accepted = send(authed(post(ApiPaths.PLANNER_TRIP_PLAN_JOBS, s.tripId()), TOKEN_USER_A)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{}"));
        String body = accepted.getContentAsString(StandardCharsets.UTF_8);
        assertThat(accepted.getStatus()).as(body).isEqualTo(202);
        String id = JsonPath.read(body, "$.data.id");
        for (int i = 0; i < 200; i++) {
            String status = ok(authed(get(ApiPaths.PLANNER_PLAN_JOB_BY_ID, id), TOKEN_USER_A)).read("$.data.status");
            if (!"queued".equals(status) && !"running".equals(status)) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("still running");
    }

    /** Hỏi La Cà với AI giả luôn trả {@code change}, chờ tới khi có câu trả lời. */
    private DocumentContext ask(Saved s, AtomicReference<AssistantModel.Request> sent, Change change) throws Exception {
        AssistantModel fake = r -> {
            sent.set(r);
            return new AssistantModel.Reply(AssistantModel.Outcome.CHANGE, "Mình đổi nhé.", List.of(), List.of(change));
        };
        ReflectionTestUtils.setField(runner, "model", fake);
        MockHttpServletResponse accepted = send(authed(post(ApiPaths.ASSISTANT_MESSAGES), TOKEN_USER_A)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"conversationId\":null,\"tripId\":\"" + s.tripId()
                        + "\",\"text\":\"Đổi điểm đầu ngày 1\"}"));
        String body = accepted.getContentAsString(StandardCharsets.UTF_8);
        assertThat(accepted.getStatus()).as(body).isEqualTo(202);
        String id = JsonPath.read(body, "$.data.reply.id");
        for (int i = 0; i < 200; i++) {
            DocumentContext reply = ok(authed(get(ApiPaths.ASSISTANT_MESSAGE, id), TOKEN_USER_A));
            if (!"pending".equals(reply.read("$.data.status"))) {
                return reply;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("still pending");
    }

    private static long tickets(DocumentContext itinerary) {
        List<Number> amounts = itinerary.read(TICKETS + ".amountVnd");
        assertThat(amounts).hasSize(1);
        return amounts.get(0).longValue();
    }

    private static MockHttpServletRequestBuilder budget(Saved s, int version, String value) {
        return patchA(s, "{\"version\":" + version + ",\"budgetVnd\":" + value + "}");
    }

    private static MockHttpServletRequestBuilder patchA(Saved s, String body) {
        return authed(patch(ApiPaths.ITINERARY_TRIP_ACTIVITY, s.tripId(), s.a().id()), TOKEN_USER_A)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }

    private DocumentContext ok(MockHttpServletRequestBuilder request) throws Exception {
        MockHttpServletResponse r = send(request);
        String body = r.getContentAsString(StandardCharsets.UTF_8);
        assertThat(r.getStatus()).as(body).isEqualTo(200);
        return JsonPath.parse(body);
    }
}
