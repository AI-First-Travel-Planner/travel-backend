package com.aitravelplanner.itinerary.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.itinerary.application.ItineraryService;
import com.aitravelplanner.planner.application.PlanJobRunner;
import com.aitravelplanner.planner.application.PlanPipeline;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P04;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.count;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.patchTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** TASK-016 · FR-T016-1 → 3, 5, 6 · AC-T016-1 → 6 — {@code POST /itinerary/trips/{tripId}/itinerary/selection}. */
@WebLayerTest
class ItinerarySelectionIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ItineraryService itineraryService;

    @Autowired
    PlanJobRunner jobRunner;

    @Autowired
    PlanPipeline pipeline;

    @Autowired
    Clock clock;

    @BeforeEach
    @AfterEach
    void reset() {
        jdbc.execute("DROP TRIGGER IF EXISTS tg_fail_itinerary_activity ON itinerary_activity");
        TestData.reset(jdbc);
    }

    /** Chuyến đi + job {@code succeeded} với 3 phương án; phương án 2 dùng P04 ngày 1. */
    record Fixture(String tripId, UUID jobId, List<UUID> options, List<Act> rank2) {
    }

    Fixture fixture(String token) throws Exception {
        String tripId = createTrip(mvc, token);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        List<Act> r1 = List.of(Act.of(1, P01, "09:00", "10:00"), Act.of(2, P02, "09:00", "10:00"));
        List<Act> r2 = List.of(Act.of(1, P04, "09:00", "10:30"), Act.of(1, P01, "11:00", "12:00"),
                Act.of(2, P02, "14:00", "15:00"));
        List<Act> r3 = List.of(Act.of(1, P02, "09:00", "10:00"), Act.of(2, P01, "09:00", "10:00"));
        List<UUID> options = List.of(insertOption(jdbc, job, 1, "valid", r1), insertOption(jdbc, job, 2, "valid", r2),
                insertOption(jdbc, job, 3, "valid", r3));
        return new Fixture(tripId, job, options, r2);
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andReturn().getResponse();
    }

    static String code(MockHttpServletResponse r) throws Exception {
        return JsonPath.read(r.getContentAsString(), "$.error.code");
    }

    int itineraries(String tripId) {
        return count(jdbc, "SELECT count(*) FROM itinerary WHERE trip_id = ?", UUID.fromString(tripId));
    }

    int options(UUID job) {
        return count(jdbc, "SELECT count(*) FROM plan_option WHERE job_id = ?", job);
    }

    @Test
    void selectRank2_201_itineraryIsOption2_otherOptionsDiscarded_tripUpdated() throws Exception {
        Fixture f = fixture(TOKEN_USER_A);

        MockHttpServletResponse r = send(select(f.tripId(), TOKEN_USER_A, UUID.randomUUID().toString(), f.jobId(),
                f.options().get(1)));

        assertThat(r.getStatus()).isEqualTo(201);
        String json = r.getContentAsString();
        Map<String, Object> data = JsonPath.read(json, "$.data");
        assertThat(data.keySet()).containsExactlyInAnyOrder("tripId", "version", "sourceOptionKind", "timezone",
                "mismatch", "days", "unscheduledSuggestions", "lodgingOptions", "costEstimate", "selectedAt",
                "updatedAt");
        assertThat((String) JsonPath.read(json, "$.data.tripId")).isEqualTo(f.tripId());
        assertThat((Integer) JsonPath.read(json, "$.data.version")).isEqualTo(1);
        assertThat((String) JsonPath.read(json, "$.data.sourceOptionKind")).isEqualTo("valid");
        assertThat((String) JsonPath.read(json, "$.data.timezone")).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat((Boolean) JsonPath.read(json, "$.data.mismatch.isMismatched")).isFalse();
        List<String> day1 = JsonPath.read(json, "$.data.days[0].activities[*].id");
        List<String> day2 = JsonPath.read(json, "$.data.days[1].activities[*].id");
        assertThat(day1).containsExactly(f.rank2().get(0).id().toString(), f.rank2().get(1).id().toString());
        assertThat(day2).containsExactly(f.rank2().get(2).id().toString());
        assertThat((String) JsonPath.read(json, "$.data.days[0].activities[0].place.id")).isEqualTo(P04);
        assertThat((String) JsonPath.read(json, "$.data.days[0].activities[0].place.name")).isNotBlank();
        assertThat((String) JsonPath.read(json, "$.data.days[0].activities[0].startTime")).isEqualTo("09:00");
        assertThat((String) JsonPath.read(json, "$.data.days[0].activities[0].endTime")).isEqualTo("10:30");
        assertThat((Boolean) JsonPath.read(json, "$.data.costEstimate.isEstimate")).isTrue();
        assertThat((Integer) JsonPath.read(json, "$.data.costEstimate.travelerCountUsed")).isEqualTo(2);

        assertThat(options(f.jobId())).isZero();
        assertThat(itineraries(f.tripId())).isEqualTo(1);

        String trip = send(getTrip(f.tripId(), TOKEN_USER_A)).getContentAsString();
        assertThat((Boolean) JsonPath.read(trip, "$.data.hasItinerary")).isTrue();
        assertThat((Boolean) JsonPath.read(trip, "$.data.itineraryMismatch")).isFalse();
        assertThat((Object) JsonPath.read(trip, "$.data.planning")).isNull();
        assertThat((Integer) JsonPath.read(trip, "$.data.version")).isEqualTo(1);

        String list = send(authed(get(ApiPaths.TRIP_TRIPS), TOKEN_USER_A)).getContentAsString();
        List<Boolean> has = JsonPath.read(list, "$.data[?(@.id == '" + f.tripId() + "')].hasItinerary");
        assertThat(has).containsExactly(true);
    }

    /** Luồng thật: job mock 2 điểm đến ⇒ chọn phương án 1 ⇒ lịch trình giữ đúng hoạt động và chặng liên tỉnh. */
    @Test
    void realJob_twoDestinations_selectRank1_keepsActivitiesAndIntercityLeg() throws Exception {
        String start = ItineraryTestSupport.start().toString();
        String end = ItineraryTestSupport.start().plusDays(2).toString();
        String tripJson = "{\"destinationIds\":[\"" + ItineraryTestSupport.DA_NANG
                + "\",\"01900000-0000-7000-8000-000000000003\"],\"startDate\":\"" + start + "\",\"endDate\":\"" + end
                + "\",\"budgetVnd\":9000000,\"travelerCount\":2}";
        String trip = mvc.perform(authed(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .post(ApiPaths.TRIP_TRIPS), TOKEN_USER_A)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(tripJson))
                .andReturn().getResponse().getContentAsString();
        String tripId = JsonPath.read(trip, "$.data.id");
        String job = mvc.perform(authed(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .post(ApiPaths.PLANNER_TRIP_PLAN_JOBS, tripId), TOKEN_USER_A)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{}"))
                .andReturn().getResponse().getContentAsString();
        String jobId = JsonPath.read(job, "$.data.id");
        long deadline = System.currentTimeMillis() + 20_000;
        String status;
        do {
            Thread.sleep(100);
            status = JsonPath.read(send(authed(get(ApiPaths.PLANNER_PLAN_JOB_BY_ID, jobId), TOKEN_USER_A))
                    .getContentAsString(), "$.data.status");
        } while ((status.equals("queued") || status.equals("running")) && System.currentTimeMillis() < deadline);
        assertThat(status).isEqualTo("succeeded");
        String options = send(authed(get(ApiPaths.PLANNER_PLAN_JOB_OPTIONS, jobId), TOKEN_USER_A)).getContentAsString();
        String optionId = JsonPath.read(options, "$.data[0].id");

        MockHttpServletResponse r = send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), jobId, optionId));

        assertThat(r.getStatus()).isEqualTo(201);
        String json = r.getContentAsString();
        assertThat((List<String>) JsonPath.read(json, "$.data.days[*].activities[*].id"))
                .isEqualTo(JsonPath.read(options, "$.data[0].days[*].activities[*].id"));
        assertThat((List<String>) JsonPath.read(json, "$.data.days[*].activities[*].startTime"))
                .isEqualTo(JsonPath.read(options, "$.data[0].days[*].activities[*].startTime"));
        assertThat((List<Object>) JsonPath.read(json, "$.data.days[*].legs[*]"))
                .isEqualTo(JsonPath.read(options, "$.data[0].days[*].legs[*]"));
        assertThat((List<?>) JsonPath.read(json, "$.data.days[*].legs[?(@.scope == 'intercity')]")).hasSize(1);
        assertThat((Object) JsonPath.read(json, "$.data.costEstimate.totalVnd"))
                .isEqualTo(JsonPath.read(options, "$.data[0].costEstimate.totalVnd"));
        assertThat((List<?>) JsonPath.read(json, "$.data.days[*].isIntercityTravelDay"))
                .isEqualTo(JsonPath.read(options, "$.data[0].days[*].isIntercityTravelDay"));
    }

    /** TASK-036 TC-07: chuyến đi chọn máy bay, bảng có ĐN → Hội An ⇒ chặng liên tỉnh của lịch trình mang số liệu bảng. */
    @Test
    void realJob_intercityTransport_legReadsIntercityTable() throws Exception {
        jdbc.update("DELETE FROM intercity_leg");
        try {
            jdbc.update("""
                    INSERT INTO intercity_leg (from_destination_id, to_destination_id, transport_mode, duration_minutes,
                                               distance_meters, source_name, updated_at)
                    VALUES (?, '01900000-0000-7000-8000-000000000003', 'plane', 45, 30000, 'Danang Hoian Trips',
                            '2026-12-08T17:00:00Z')""", UUID.fromString(ItineraryTestSupport.DA_NANG));
            String start = ItineraryTestSupport.start().toString();
            String end = ItineraryTestSupport.start().plusDays(2).toString();
            String tripJson = "{\"destinationIds\":[\"" + ItineraryTestSupport.DA_NANG
                    + "\",\"01900000-0000-7000-8000-000000000003\"],\"startDate\":\"" + start
                    + "\",\"endDate\":\"" + end
                    + "\",\"budgetVnd\":9000000,\"travelerCount\":2,\"intercityTransport\":\"plane\"}";
            String trip = mvc.perform(authed(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                    .post(ApiPaths.TRIP_TRIPS), TOKEN_USER_A)
                            .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(tripJson))
                    .andReturn().getResponse().getContentAsString();
            String tripId = JsonPath.read(trip, "$.data.id");
            String job = mvc.perform(authed(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                    .post(ApiPaths.PLANNER_TRIP_PLAN_JOBS, tripId), TOKEN_USER_A)
                            .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{}"))
                    .andReturn().getResponse().getContentAsString();
            String jobId = JsonPath.read(job, "$.data.id");
            long deadline = System.currentTimeMillis() + 20_000;
            String status;
            do {
                Thread.sleep(100);
                status = JsonPath.read(send(authed(get(ApiPaths.PLANNER_PLAN_JOB_BY_ID, jobId), TOKEN_USER_A))
                        .getContentAsString(), "$.data.status");
            } while ((status.equals("queued") || status.equals("running")) && System.currentTimeMillis() < deadline);
            assertThat(status).isEqualTo("succeeded");
            String options = send(authed(get(ApiPaths.PLANNER_PLAN_JOB_OPTIONS, jobId), TOKEN_USER_A))
                    .getContentAsString();
            String optionId = JsonPath.read(options, "$.data[0].id");

            MockHttpServletResponse r = send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), jobId,
                    optionId));

            assertThat(r.getStatus()).isEqualTo(201);
            String json = r.getContentAsString();
            assertThat((List<String>) JsonPath.read(json, "$.data.days[*].legs[?(@.scope == 'intercity')].transportMode"))
                    .containsExactly("plane");
            assertThat((List<Integer>) JsonPath.read(json,
                    "$.data.days[*].legs[?(@.scope == 'intercity')].duration.minutes")).containsExactly(45);
            assertThat((List<Integer>) JsonPath.read(json,
                    "$.data.days[*].legs[?(@.scope == 'intercity')].distance.meters")).containsExactly(30000);
            assertThat((List<String>) JsonPath.read(json,
                    "$.data.days[*].legs[?(@.scope == 'intercity')].source.name")).containsExactly("Danang Hoian Trips");
        } finally {
            jdbc.update("DELETE FROM intercity_leg");
        }
    }

    @Test
    void tripWithoutItinerary_hasItineraryFalse() throws Exception {
        Fixture f = fixture(TOKEN_USER_A);
        String trip = send(getTrip(f.tripId(), TOKEN_USER_A)).getContentAsString();
        assertThat((Boolean) JsonPath.read(trip, "$.data.hasItinerary")).isFalse();
    }

    @Test
    void sameKey_replays201_otherKeySameOption_200_otherOption_410() throws Exception {
        Fixture f = fixture(TOKEN_USER_A);
        String key = UUID.randomUUID().toString();
        MockHttpServletResponse first = send(select(f.tripId(), TOKEN_USER_A, key, f.jobId(), f.options().get(1)));
        assertThat(first.getStatus()).isEqualTo(201);

        MockHttpServletResponse replay = send(select(f.tripId(), TOKEN_USER_A, key, f.jobId(), f.options().get(1)));
        assertThat(replay.getStatus()).isEqualTo(201);
        assertThat(replay.getHeader(IdempotencyInterceptor.REPLAYED_HEADER)).isEqualTo("true");
        assertThat(replay.getContentAsString()).isEqualTo(first.getContentAsString());

        MockHttpServletResponse again = send(select(f.tripId(), TOKEN_USER_A, UUID.randomUUID().toString(),
                f.jobId(), f.options().get(1)));
        assertThat(again.getStatus()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(again.getContentAsString(), "$.data.version")).isEqualTo(1);

        MockHttpServletResponse other = send(select(f.tripId(), TOKEN_USER_A, UUID.randomUUID().toString(),
                f.jobId(), f.options().get(0)));
        assertThat(other.getStatus()).isEqualTo(410);
        assertThat(code(other)).isEqualTo("PLANNER_OPTIONS_DISCARDED");
        assertThat(itineraries(f.tripId())).isEqualTo(1);
    }

    @Test
    void jobStates_and_unknownIds() throws Exception {
        Fixture f = fixture(TOKEN_USER_A);
        UUID running = UUID.randomUUID();
        // job running của cùng chuyến đi (unique một phần chỉ chặn job đang chạy thứ hai)
        jdbc.update("INSERT INTO plan_job (id, trip_id, kind, status, created_at) VALUES (?, ?, 'initial', 'running', now())",
                running, UUID.fromString(f.tripId()));
        MockHttpServletResponse r = send(select(f.tripId(), TOKEN_USER_A, UUID.randomUUID().toString(), running,
                UUID.randomUUID()));
        assertThat(r.getStatus()).isEqualTo(409);
        assertThat(code(r)).isEqualTo("PLANNER_JOB_NOT_COMPLETED");

        UUID failed = insertJob(jdbc, f.tripId(), "failed");
        r = send(select(f.tripId(), TOKEN_USER_A, UUID.randomUUID().toString(), failed, UUID.randomUUID()));
        assertThat(r.getStatus()).isEqualTo(409);

        UUID cancelled = insertJob(jdbc, f.tripId(), "cancelled");
        r = send(select(f.tripId(), TOKEN_USER_A, UUID.randomUUID().toString(), cancelled, UUID.randomUUID()));
        assertThat(r.getStatus()).isEqualTo(410);
        assertThat(code(r)).isEqualTo("PLANNER_OPTIONS_DISCARDED");

        r = send(select(f.tripId(), TOKEN_USER_A, UUID.randomUUID().toString(), f.jobId(), UUID.randomUUID()));
        assertThat(r.getStatus()).isEqualTo(404);
        assertThat(code(r)).isEqualTo("PLANNER_OPTION_NOT_FOUND");

        r = send(select(f.tripId(), TOKEN_USER_A, UUID.randomUUID().toString(), UUID.randomUUID(),
                f.options().get(0)));
        assertThat(r.getStatus()).isEqualTo(404);
        assertThat(code(r)).isEqualTo("PLANNER_OPTION_NOT_FOUND");

        // job của chuyến đi khác (cùng tài khoản)
        Fixture other = fixture(TOKEN_USER_A);
        r = send(select(f.tripId(), TOKEN_USER_A, UUID.randomUUID().toString(), other.jobId(),
                other.options().get(0)));
        assertThat(r.getStatus()).isEqualTo(404);
        assertThat(code(r)).isEqualTo("PLANNER_OPTION_NOT_FOUND");
        assertThat(options(other.jobId())).isEqualTo(3);

        // chuyến đi của người khác
        r = send(select(f.tripId(), TOKEN_USER_B, UUID.randomUUID().toString(), f.jobId(), f.options().get(0)));
        assertThat(r.getStatus()).isEqualTo(404);
        assertThat(code(r)).isEqualTo("TRIP_NOT_FOUND");

        r = send(select(f.tripId(), TOKEN_USER_A, UUID.randomUUID().toString(), f.jobId(), null));
        assertThat(r.getStatus()).isEqualTo(422);
        assertThat(code(r)).isEqualTo("COMMON_VALIDATION_FAILED");

        assertThat(options(f.jobId())).isEqualTo(3);
        assertThat(itineraries(f.tripId())).isZero();
    }

    @Test
    void newJobAfterItinerary_select_replacesItinerary_version2_clearsMismatch() throws Exception {
        Fixture f = fixture(TOKEN_USER_A);
        assertThat(send(select(f.tripId(), TOKEN_USER_A, UUID.randomUUID().toString(), f.jobId(),
                f.options().get(0))).getStatus()).isEqualTo(201);
        // đổi ngày ⇒ cờ lệch bật (đã có lịch trình)
        String start = ItineraryTestSupport.start().plusDays(1).toString();
        String end = ItineraryTestSupport.start().plusDays(2).toString();
        assertThat(send(patchTrip(f.tripId(), TOKEN_USER_A, "{\"version\":1,\"startDate\":\"" + start
                + "\",\"endDate\":\"" + end + "\"}")).getStatus()).isEqualTo(200);
        String trip = send(getTrip(f.tripId(), TOKEN_USER_A)).getContentAsString();
        assertThat((Boolean) JsonPath.read(trip, "$.data.itineraryMismatch")).isTrue();

        UUID job2 = insertJob(jdbc, f.tripId(), "succeeded");
        Act a = Act.of(1, P02, "13:00", "14:00");
        UUID opt = insertOption(jdbc, job2, 1, "valid", List.of(a, Act.of(2, P01, "09:00", "10:00")));

        MockHttpServletResponse r = send(select(f.tripId(), TOKEN_USER_A, UUID.randomUUID().toString(), job2, opt));

        assertThat(r.getStatus()).isEqualTo(201);
        assertThat((Integer) JsonPath.read(r.getContentAsString(), "$.data.version")).isEqualTo(2);
        assertThat((String) JsonPath.read(r.getContentAsString(), "$.data.days[0].activities[0].id"))
                .isEqualTo(a.id().toString());
        assertThat((Boolean) JsonPath.read(r.getContentAsString(), "$.data.mismatch.isMismatched")).isFalse();
        assertThat(itineraries(f.tripId())).isEqualTo(1);
        assertThat(count(jdbc, "SELECT count(*) FROM itinerary_activity a JOIN itinerary_day d ON d.id = a.day_id "
                + "JOIN itinerary i ON i.id = d.itinerary_id WHERE i.trip_id = ?", UUID.fromString(f.tripId())))
                .isEqualTo(2);
        trip = send(getTrip(f.tripId(), TOKEN_USER_A)).getContentAsString();
        assertThat((Boolean) JsonPath.read(trip, "$.data.itineraryMismatch")).isFalse();
        assertThat((List<?>) JsonPath.read(trip, "$.data.itineraryMismatchReasons")).isEmpty();
    }

    @Test
    void alternativeOption_violationsBecomeWarnings() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        Act late = Act.of(1, P01, "18:00", "19:00");          // P01 mở 08:00–17:00
        Act first = Act.of(2, P01, "09:00", "10:30");
        Act overlap = Act.of(2, P04, "10:00", "11:00");       // chồng giờ với first
        UUID opt = insertOption(jdbc, job, 1, "alternative", List.of(late, first, overlap));

        MockHttpServletResponse r = send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, opt));

        assertThat(r.getStatus()).isEqualTo(201);
        String json = r.getContentAsString();
        assertThat((String) JsonPath.read(json, "$.data.sourceOptionKind")).isEqualTo("alternative");
        assertThat((List<String>) JsonPath.read(json, "$.data.days[0].activities[0].warnings[*].type"))
                .containsExactly("outside_opening_hours");
        assertThat((List<String>) JsonPath.read(json, "$.data.days[1].activities[0].warnings")).isEmpty();
        assertThat((List<String>) JsonPath.read(json, "$.data.days[1].activities[1].warnings[*].type"))
                .containsExactly("time_overlap");
        assertThat((String) JsonPath.read(json, "$.data.days[1].activities[1].warnings[0].relatedActivityId"))
                .isEqualTo(first.id().toString());
    }

    @Test
    void concurrentSelectionsOfDifferentOptions_exactlyOneWins() throws Exception {
        Fixture f = fixture(TOKEN_USER_A);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                UUID option = f.options().get(i);
                results.add(pool.submit(() -> {
                    go.await();
                    return send(select(f.tripId(), TOKEN_USER_A, UUID.randomUUID().toString(), f.jobId(), option))
                            .getStatus();
                }));
            }
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> fu : results) {
                statuses.add(fu.get(20, TimeUnit.SECONDS));
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 410);
        } finally {
            pool.shutdownNow();
        }
        assertThat(itineraries(f.tripId())).isEqualTo(1);
        assertThat(options(f.jobId())).isZero();
    }

    @Test
    void writeFailure_rollsBack_optionsKept_retrySameKeySucceeds() throws Exception {
        Fixture f = fixture(TOKEN_USER_A);
        jdbc.execute("CREATE OR REPLACE FUNCTION fail_itinerary_activity() RETURNS trigger AS $$ "
                + "BEGIN RAISE EXCEPTION 'simulated write failure'; END; $$ LANGUAGE plpgsql");
        jdbc.execute("CREATE TRIGGER tg_fail_itinerary_activity BEFORE INSERT ON itinerary_activity "
                + "FOR EACH ROW EXECUTE FUNCTION fail_itinerary_activity()");
        String key = UUID.randomUUID().toString();

        MockHttpServletResponse failed = send(select(f.tripId(), TOKEN_USER_A, key, f.jobId(), f.options().get(1)));

        assertThat(failed.getStatus()).isEqualTo(500);
        assertThat(options(f.jobId())).isEqualTo(3);
        assertThat(itineraries(f.tripId())).isZero();

        jdbc.execute("DROP TRIGGER tg_fail_itinerary_activity ON itinerary_activity");
        MockHttpServletResponse retry = send(select(f.tripId(), TOKEN_USER_A, key, f.jobId(), f.options().get(1)));
        assertThat(retry.getStatus()).isEqualTo(201);
        assertThat(itineraries(f.tripId())).isEqualTo(1);
    }

    /** Lịch vừa chọn từ job chạy thật (AI giả): phương án 1 và lịch trả về khi chọn. */
    record Planned(String tripId, String options, String selected) {

        Object optionDining() {
            return dining(options, "$.data[0]");
        }

        Object selectedDining() {
            return dining(selected, "$.data");
        }
    }

    static Object dining(String json, String root) {
        List<Object> c = JsonPath.read(json, root + ".costEstimate.categories[?(@.category == 'dining')]");
        assertThat(c).hasSize(1);
        return c.get(0);
    }

    static OffsetDateTime at(int dayOffset, String time) {
        return ItineraryTestSupport.start().plusDays(dayOffset).atTime(LocalTime.parse(time))
                .atOffset(ZoneOffset.ofHours(7));
    }

    void daySpread(boolean on) {
        pipeline.setDaySpread(on);
        itineraryService.setDaySpread(on);
    }

    void clocks(Clock jobClock, Clock selectClock) {
        ReflectionTestUtils.setField(jobRunner, "clock", jobClock);
        ReflectionTestUtils.setField(itineraryService, "clock", selectClock);
    }

    /** Chuyến 3 ngày Đà Nẵng, tạo phương án lúc {@code generated}, chọn phương án 1 lúc {@code selected}. */
    Planned plan(OffsetDateTime generated, OffsetDateTime selected) throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        assertThat(send(patchTrip(tripId, TOKEN_USER_A, "{\"version\":1,\"endDate\":\""
                + ItineraryTestSupport.start().plusDays(2) + "\"}")).getStatus()).isEqualTo(200);
        clocks(Clock.fixed(generated.toInstant(), ZoneOffset.UTC), Clock.fixed(selected.toInstant(), ZoneOffset.UTC));
        try {
            String job = send(authed(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .post(ApiPaths.PLANNER_TRIP_PLAN_JOBS, tripId), TOKEN_USER_A)
                    .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{}"))
                    .getContentAsString();
            String jobId = JsonPath.read(job, "$.data.id");
            long deadline = System.currentTimeMillis() + 20_000;
            String status;
            do {
                Thread.sleep(100);
                status = JsonPath.read(send(authed(get(ApiPaths.PLANNER_PLAN_JOB_BY_ID, jobId), TOKEN_USER_A))
                        .getContentAsString(), "$.data.status");
            } while ((status.equals("queued") || status.equals("running")) && System.currentTimeMillis() < deadline);
            assertThat(status).isEqualTo("succeeded");
            String options = send(authed(get(ApiPaths.PLANNER_PLAN_JOB_OPTIONS, jobId), TOKEN_USER_A))
                    .getContentAsString();
            MockHttpServletResponse r = send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), jobId,
                    JsonPath.read(options, "$.data[0].id")));
            assertThat(r.getStatus()).isEqualTo(201);
            return new Planned(tripId, options, r.getContentAsString());
        } finally {
            clocks(clock, clock);
        }
    }

    Object savedDining(String tripId) throws Exception {
        return dining(send(ItineraryTestSupport.getItinerary(tripId, TOKEN_USER_A)).getContentAsString(), "$.data");
    }

    /** Tiền ăn khi không còn biết giờ tạo: ngày 1 đủ ba bữa. */
    Object diningWithoutGenerationTime(String tripId) throws Exception {
        jdbc.update("UPDATE plan_job SET started_at = NULL WHERE trip_id = ?", UUID.fromString(tripId));
        return savedDining(tripId);
    }

    /** TASK-163 TC-01, TC-05: tạo 15:00 ngày đi ⇒ ngày 1 chỉ có bữa tối, tiền ăn bằng phương án, kể cả sau lần tạo mới. */
    @Test
    void task163_tc01_tc05_generatedOnFirstDay_diningEqualsOption() throws Exception {
        daySpread(true);
        try {
            Planned p = plan(at(0, "15:00"), at(0, "15:05"));

            assertThat(p.selectedDining()).isEqualTo(p.optionDining());
            assertThat(savedDining(p.tripId())).isEqualTo(p.optionDining());

            UUID again = insertJob(jdbc, p.tripId(), "succeeded");
            jdbc.update("UPDATE plan_job SET started_at = ?, finished_at = ? WHERE id = ?", at(0, "18:30"),
                    at(0, "18:31"), again);
            assertThat(savedDining(p.tripId())).isEqualTo(p.optionDining());

            assertThat(diningWithoutGenerationTime(p.tripId())).isNotEqualTo(p.optionDining());
        } finally {
            daySpread(false);
        }
    }

    /** TASK-163 TC-02: tạo hôm trước, tới ngày đi mới chọn ⇒ ngày 1 đủ ba bữa. */
    @Test
    void task163_tc02_generatedDayBefore_selectedOnFirstDay_allMeals() throws Exception {
        daySpread(true);
        try {
            Planned p = plan(at(-1, "15:00"), at(0, "10:00"));

            assertThat(p.selectedDining()).isEqualTo(p.optionDining());
            assertThat(savedDining(p.tripId())).isEqualTo(p.optionDining());
            assertThat(diningWithoutGenerationTime(p.tripId())).isEqualTo(p.optionDining());
        } finally {
            daySpread(false);
        }
    }

    /** TASK-163 TC-04: như TC-01, tắt cờ ⇒ bằng kết quả cũ, giờ tạo không ảnh hưởng. */
    @Test
    void task163_tc04_flagOff_sameAsBefore() throws Exception {
        Planned p = plan(at(0, "15:00"), at(0, "15:05"));

        Object saved = savedDining(p.tripId());

        assertThat(p.selectedDining()).isEqualTo(saved);
        assertThat(saved).isEqualTo(p.optionDining());
        assertThat(diningWithoutGenerationTime(p.tripId())).isEqualTo(saved);
    }

    // TASK-169 TC-11 · AC-T169-7, AC-BE-36.8 — P04 đang "Chưa xếp giờ" do người dùng thêm, phương án mới đã xếp P04
    @Test
    void task169_tc11_userAddedPlaceScheduledByNewOption_shownOnce_sameOptionAgain200() throws Exception {
        String p03 = "01900000-0000-7000-8000-0000000e0203";
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID first = insertJob(jdbc, tripId, "succeeded");
        UUID old = insertOption(jdbc, first, 1, "valid", List.of(Act.of(1, P01, "09:00", "10:00")), List.of(
                ItineraryTestSupport.suggestion(P04, "user_added", 1),
                ItineraryTestSupport.suggestion(p03, "user_added", 2),
                ItineraryTestSupport.suggestion(P02, "no_time_slot", 1)));
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), first, old)).getStatus())
                .isEqualTo(201);
        UUID second = insertJob(jdbc, tripId, "succeeded");
        UUID option = insertOption(jdbc, second, 1, "valid",
                List.of(Act.of(1, P01, "09:00", "10:00"), Act.of(2, P04, "09:00", "10:30")));

        MockHttpServletResponse r = send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), second, option));

        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        String json = r.getContentAsString();
        assertThat((List<String>) JsonPath.read(json, "$.data.days[1].activities[*].place.id")).containsExactly(P04);
        assertThat((List<String>) JsonPath.read(json, "$.data.unscheduledSuggestions[*].place.id"))
                .containsExactly(p03);
        assertThat((List<String>) JsonPath.read(json, "$.data.unscheduledSuggestions[*].reason"))
                .containsExactly("user_added");
        assertThat((List<String>) JsonPath.read(json, "$.data.unscheduledSuggestions[*].date"))
                .containsExactly(ItineraryTestSupport.start().plusDays(1).toString());

        MockHttpServletResponse again = send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), second,
                option));
        assertThat(again.getStatus()).isEqualTo(200);
        for (String path : List.of("$.data.version", "$.data.days", "$.data.unscheduledSuggestions")) {
            assertThat((Object) JsonPath.read(again.getContentAsString(), path)).isEqualTo(JsonPath.read(json, path));
        }
    }

    // TASK-169 TC-11 · §6.4 — điểm đến đã bỏ khỏi chuyến ⇒ bỏ dòng
    @Test
    void task169_tc11_userAddedPlaceOfRemovedDestination_dropped() throws Exception {
        String hoiAn = "01900000-0000-7000-8000-0000000e0301";
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID first = insertJob(jdbc, tripId, "succeeded");
        UUID old = insertOption(jdbc, first, 1, "valid", List.of(Act.of(1, P01, "09:00", "10:00")),
                List.of(ItineraryTestSupport.suggestion(hoiAn, "user_added", 1)));
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), first, old)).getStatus())
                .isEqualTo(201);
        UUID second = insertJob(jdbc, tripId, "succeeded");
        UUID option = insertOption(jdbc, second, 1, "valid", List.of(Act.of(1, P01, "09:00", "10:00")));

        MockHttpServletResponse r = send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), second, option));

        assertThat(r.getStatus()).isEqualTo(201);
        assertThat((List<?>) JsonPath.read(r.getContentAsString(), "$.data.unscheduledSuggestions")).isEmpty();
    }
}
