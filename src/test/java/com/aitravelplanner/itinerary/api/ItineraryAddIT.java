package com.aitravelplanner.itinerary.api;

import com.aitravelplanner.common.idempotency.IdempotencyFaults;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.integrations.places.PlaceSource;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.itinerary.application.ItineraryLegRecalculator;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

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
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.DA_NANG;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P04;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.count;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.start;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.suggestion;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** TASK-169 §10 TC-01 → TC-09 — thêm nơi có sẵn, bỏ một dòng "Chưa xếp giờ" ({@code itinerary-api.md} §2.11, §2.12). */
@WebLayerTest
class ItineraryAddIT {

    static final String ACTIVITIES = "/api/app/v1/itinerary/trips/{tripId}/itinerary/activities";
    static final String SUGGESTION = "/api/app/v1/itinerary/trips/{tripId}/itinerary/unscheduled-suggestions/{id}";
    /** Nơi mẫu Đà Nẵng chưa biết thời lượng. */
    static final String P03_NO_DURATION = "01900000-0000-7000-8000-0000000e0203";
    static final String HA_NOI_PLACE = "01900000-0000-7000-8000-0000000e0101";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    IdempotencyFaults faults;

    @MockitoSpyBean
    ItineraryLegRecalculator legs;

    @MockitoSpyBean
    PlaceSource source;

    @BeforeEach
    @AfterEach
    void clean() {
        faults.clear();
        reset(legs);
        reset(source);
        TestData.reset(jdbc);
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andReturn().getResponse();
    }

    static String key() {
        return UUID.randomUUID().toString();
    }

    /** Lịch version 1: ngày 1 có P01 09:00–10:00, ngày 2 có P02 14:00–15:00; {@code suggestions} ở "Chưa xếp giờ". */
    String saved(String... suggestions) throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        UUID option = insertOption(jdbc, job, 1, "valid",
                List.of(Act.of(1, P01, "09:00", "10:00"), Act.of(2, P02, "14:00", "15:00")), List.of(suggestions));
        assertThat(send(select(tripId, TOKEN_USER_A, key(), job, option)).getStatus()).isEqualTo(201);
        return tripId;
    }

    /** Body {@code source = catalog}, ngày {@code day} của lịch; {@code start}, {@code minutes} là JSON hoặc {@code null}. */
    static String body(int version, String placeId, int day, String start, Integer minutes) {
        return "{\"itineraryVersion\":" + version + ",\"source\":\"catalog\",\"placeId\":\"" + placeId
                + "\",\"date\":\"" + date(day) + "\",\"startTime\":" + (start == null ? "null" : "\"" + start + "\"")
                + ",\"durationMinutes\":" + minutes + "}";
    }

    static String date(int day) {
        return start().plusDays(day - 1L).toString();
    }

    MockHttpServletRequestBuilder add(String tripId, String token, String key, String json) {
        return authed(post(ACTIVITIES, tripId), token).header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON).content(json);
    }

    MockHttpServletResponse add(String tripId, String json) throws Exception {
        return send(add(tripId, TOKEN_USER_A, key(), json));
    }

    MockHttpServletRequestBuilder remove(String tripId, String token, String suggestionId, String query) {
        return authed(delete(SUGGESTION + query, tripId, suggestionId), token);
    }

    String itinerary(String tripId) throws Exception {
        return send(getItinerary(tripId, TOKEN_USER_A)).getContentAsString();
    }

    static List<Map<String, Object>> activitiesOf(String json, String root, int day, String placeId) {
        return JsonPath.read(json, root + ".days[" + (day - 1) + "].activities[?(@.place.id == '" + placeId + "')]");
    }

    static List<Map<String, Object>> suggestions(String json, String root) {
        return JsonPath.read(json, root + ".unscheduledSuggestions");
    }

    static int version(String json, String root) {
        return JsonPath.read(json, root + ".version");
    }

    static String code(MockHttpServletResponse r) throws Exception {
        return JsonPath.read(r.getContentAsString(), "$.error.code");
    }

    /** {@code field code} của từng lỗi trường. */
    static List<String> fieldErrors(MockHttpServletResponse r) throws Exception {
        List<Map<String, Object>> errors = JsonPath.read(r.getContentAsString(), "$.error.details.fieldErrors");
        return errors.stream().map(e -> e.get("field") + " " + e.get("code")).toList();
    }

    int activityRows(String tripId) {
        return count(jdbc, "SELECT count(*) FROM itinerary_activity a JOIN itinerary_day d ON d.id = a.day_id "
                + "JOIN itinerary i ON i.id = d.itinerary_id WHERE i.trip_id = ?", UUID.fromString(tripId));
    }

    // TC-01 · AC-T169-1
    @Test
    void tc01_timeAndDuration_activityCreated_legsAndCostRecalculated() throws Exception {
        String tripId = saved();
        String before = itinerary(tripId);

        MockHttpServletResponse r = add(tripId, body(1, P04, 1, "11:00", 60));

        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        String json = r.getContentAsString();
        assertThat(version(json, "$.data.itinerary")).isEqualTo(2);
        Map<String, Object> added = activitiesOf(json, "$.data.itinerary", 1, P04).get(0);
        assertThat(added).containsEntry("startTime", "11:00").containsEntry("endTime", "12:00")
                .containsEntry("isManuallyEdited", true).containsEntry("isPinned", false)
                .containsEntry("date", date(1));
        assertThat((List<Object>) JsonPath.read(json, "$.data.changedActivityIds")).containsExactly(added.get("id"));
        assertThat((Object) JsonPath.read(json, "$.data.unscheduledSuggestionId")).isNull();
        List<Map<String, Object>> dayLegs = JsonPath.read(json,
                "$.data.itinerary.days[0].legs[?(@.scope == 'intracity')]");
        assertThat(dayLegs).singleElement()
                .satisfies(l -> assertThat(l).containsEntry("toActivityId", added.get("id")));
        String after = itinerary(tripId);
        assertThat(version(after, "$.data")).isEqualTo(2);
        assertThat(activitiesOf(after, "$.data", 1, P04)).hasSize(1);
        assertThat((Object) JsonPath.read(after, "$.data.days[1]")).isEqualTo(JsonPath.read(before, "$.data.days[1]"));
    }

    // TC-01 · AC-T169-1 — P01 biết 45 phút, vé 120.000đ mỗi người, chuyến 2 người
    @Test
    void tc01_durationOfPlaceUsed_ticketCounted() throws Exception {
        String tripId = saved();
        int before = JsonPath.read(itinerary(tripId), "$.data.costEstimate.totalVnd");

        MockHttpServletResponse r = add(tripId, body(1, P01, 2, "09:00", null));

        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        assertThat(activitiesOf(r.getContentAsString(), "$.data.itinerary", 2, P01)).singleElement()
                .satisfies(a -> assertThat(a).containsEntry("startTime", "09:00").containsEntry("endTime", "09:45"));
        assertThat((Integer) JsonPath.read(r.getContentAsString(), "$.data.itinerary.costEstimate.totalVnd"))
                .isGreaterThan(before);
    }

    // §6.1 — chồng giờ chỉ cảnh báo
    @Test
    void tc01_overlap_savedWithWarning() throws Exception {
        String tripId = saved();

        MockHttpServletResponse r = add(tripId, body(1, P04, 1, "09:30", 60));

        assertThat(r.getStatus()).isEqualTo(201);
        List<String> warnings = JsonPath.read(r.getContentAsString(),
                "$.data.itinerary.days[0].activities[1].warnings[*].type");
        assertThat(warnings).contains("time_overlap");
    }

    // TC-02 · AC-T169-2
    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {P04 + ",null,60", P04 + ",null,null", P03_NO_DURATION + ",10:00,null"})
    void tc02_noTimeOrUnknownDuration_goesToUnscheduled(String placeId, String startTime, Integer minutes)
            throws Exception {
        String tripId = saved();

        MockHttpServletResponse r = add(tripId, body(1, placeId, 2, startTime, minutes));

        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        String json = r.getContentAsString();
        assertThat(version(json, "$.data.itinerary")).isEqualTo(2);
        assertThat((List<?>) JsonPath.read(json, "$.data.changedActivityIds")).isEmpty();
        Object id = JsonPath.read(json, "$.data.unscheduledSuggestionId");
        assertThat(id).isNotNull();
        for (List<Map<String, Object>> rows : List.of(suggestions(json, "$.data.itinerary"),
                suggestions(itinerary(tripId), "$.data"))) {
            assertThat(rows).singleElement().satisfies(s -> {
                assertThat(s).containsEntry("id", id).containsEntry("reason", "user_added")
                        .containsEntry("date", date(2));
                assertThat((String) JsonPath.read(s, "$.place.id")).isEqualTo(placeId);
                assertThat((String) JsonPath.read(s, "$.place.name")).isNotBlank();
            });
        }
        assertThat(activityRows(tripId)).isEqualTo(2);
    }

    // TC-03 · AC-T169-2, CQ-IT-09
    @Test
    void tc03_placeAlreadyUnscheduled_oneRow_thenLeavesWhenScheduled() throws Exception {
        String tripId = saved(suggestion(P04, "no_time_slot", 1), suggestion(P03_NO_DURATION, "visit_duration_unknown", 0));

        MockHttpServletResponse again = add(tripId, body(1, P04, 2, null, null));

        assertThat(again.getStatus()).as(again.getContentAsString()).isEqualTo(201);
        List<Map<String, Object>> rows = suggestions(again.getContentAsString(), "$.data.itinerary");
        assertThat(rows).extracting(s -> JsonPath.read(s, "$.place.id") + " " + s.get("reason") + " " + s.get("date"))
                .containsExactly(P04 + " user_added " + date(2), P03_NO_DURATION + " visit_duration_unknown null");

        MockHttpServletResponse scheduled = add(tripId, body(2, P04, 1, "11:00", 60));

        assertThat(scheduled.getStatus()).isEqualTo(201);
        assertThat(suggestions(scheduled.getContentAsString(), "$.data.itinerary"))
                .extracting(s -> JsonPath.read(s, "$.place.id")).containsExactly(P03_NO_DURATION);
        assertThat(suggestions(itinerary(tripId), "$.data")).hasSize(1);
    }

    // TC-04 · AC-T169-1, AC-T169-3
    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "23:30,29,null", "23:30,30,ITINERARY_ACTIVITY_CROSSES_MIDNIGHT", "00:00,1439,null",
            "00:00,1440,ITINERARY_ACTIVITY_CROSSES_MIDNIGHT",
            "null,4,ITINERARY_DURATION_OUT_OF_RANGE", "null,5,null", "null,1440,null",
            "null,1441,ITINERARY_DURATION_OUT_OF_RANGE", "09:00,4,ITINERARY_DURATION_OUT_OF_RANGE",
            "09:00,0,ITINERARY_DURATION_OUT_OF_RANGE"})
    void tc04_durationBounds(String startTime, int minutes, String error) throws Exception {
        String tripId = saved();

        MockHttpServletResponse r = add(tripId, body(1, P04, 1, startTime, minutes));

        if (error == null) {
            assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
            return;
        }
        assertThat(r.getStatus()).isEqualTo(422);
        assertThat(code(r)).isEqualTo("ITINERARY_VALIDATION_FAILED");
        assertThat(fieldErrors(r)).containsExactly("durationMinutes " + error);
        assertThat(version(itinerary(tripId), "$.data")).isEqualTo(1);
    }

    // TC-04 — thời lượng của nơi cũng không được đẩy hoạt động qua nửa đêm: P04 90 phút
    @Test
    void tc04_placeDurationCrossesMidnight() throws Exception {
        MockHttpServletResponse r = add(saved(), body(1, P04, 1, "22:30", null));

        assertThat(r.getStatus()).isEqualTo(422);
        assertThat(fieldErrors(r)).containsExactly("durationMinutes ITINERARY_ACTIVITY_CROSSES_MIDNIGHT");
    }

    // TC-05 · AC-T169-3
    @Test
    void tc05_fieldErrors_nothingSaved() throws Exception {
        String tripId = saved(suggestion(P04, "no_time_slot", 1));
        String before = itinerary(tripId);

        assertInvalid(add(tripId, body(1, HA_NOI_PLACE, 1, "09:00", 60)), "placeId ITINERARY_PLACE_NOT_ALLOWED");
        assertInvalid(add(tripId, body(1, P04, 9, null, null)), "date ITINERARY_DAYS_MISMATCH");
        assertInvalid(add(tripId, body(1, P04, 1, null, null).replace(date(1), "hôm nay")),
                "date ITINERARY_DAYS_MISMATCH");
        for (String time : List.of("9h", "9:00", "24:00", "09:60", "09:00:00", "")) {
            assertInvalid(add(tripId, body(1, P04, 1, time, 60)), "startTime ITINERARY_TIME_FORMAT_INVALID");
        }
        assertInvalid(add(tripId, body(1, HA_NOI_PLACE, 9, "9h", 1)), "placeId ITINERARY_PLACE_NOT_ALLOWED",
                "date ITINERARY_DAYS_MISMATCH", "startTime ITINERARY_TIME_FORMAT_INVALID",
                "durationMinutes ITINERARY_DURATION_OUT_OF_RANGE");
        String after = itinerary(tripId);
        for (String path : List.of("$.data.version", "$.data.updatedAt", "$.data.days", "$.data.unscheduledSuggestions")) {
            assertThat((Object) JsonPath.read(after, path)).isEqualTo(JsonPath.read(before, path));
        }
    }

    // TC-05 · AC-T169-3
    @Test
    void tc05_retiredPlace_notAllowed() throws Exception {
        String tripId = saved();
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            List<Place> all = (List<Place>) inv.callRealMethod();
            return all.stream().filter(p -> !p.id().equals(UUID.fromString(P04))).toList();
        }).when(source).placesOf(UUID.fromString(DA_NANG));

        assertInvalid(add(tripId, body(1, P04, 1, "11:00", 60)), "placeId ITINERARY_PLACE_NOT_ALLOWED");
    }

    void assertInvalid(MockHttpServletResponse r, String... errors) throws Exception {
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(422);
        assertThat(code(r)).isEqualTo("ITINERARY_VALIDATION_FAILED");
        assertThat(fieldErrors(r)).containsExactlyInAnyOrder(errors);
    }

    // TC-05 · AC-T169-3 — dạng dữ liệu sai được báo trước khi tìm chuyến
    @Test
    void tc05_malformedBody_commonValidation() throws Exception {
        String tripId = saved();
        String ok = body(1, P04, 1, "11:00", 60);
        Map<String, String> cases = Map.of(
                "source", ok.replace("\"catalog\"", "\"manual\""),
                "placeId", ok.replace("\"placeId\":\"" + P04 + "\",", ""),
                "itineraryVersion", ok.replace("\"itineraryVersion\":1", "\"itineraryVersion\":\"1\""),
                "date", ok.replace("\"date\":\"" + date(1) + "\",", ""),
                "durationMinutes", ok.replace("\"durationMinutes\":60", "\"durationMinutes\":\"60\""));
        for (Map.Entry<String, String> c : cases.entrySet()) {
            for (String trip : List.of(tripId, UUID.randomUUID().toString())) {
                MockHttpServletResponse r = add(trip, c.getValue());
                assertThat(r.getStatus()).as(c.getKey()).isEqualTo(422);
                assertThat(code(r)).isEqualTo("COMMON_VALIDATION_FAILED");
                assertThat(fieldErrors(r)).containsExactly(c.getKey() + " COMMON_VALIDATION_FAILED");
            }
        }
        MockHttpServletResponse badPlace = add(tripId, body(1, "abc", 1, null, null));
        assertThat(badPlace.getStatus()).isEqualTo(422);
        assertThat(fieldErrors(badPlace)).containsExactly("placeId COMMON_VALIDATION_FAILED");
        MockHttpServletResponse noKey = send(authed(post(ACTIVITIES, tripId), TOKEN_USER_A)
                .contentType(MediaType.APPLICATION_JSON).content(ok));
        assertThat(code(noKey)).isEqualTo("COMMON_IDEMPOTENCY_KEY_REQUIRED");
        assertThat(version(itinerary(tripId), "$.data")).isEqualTo(1);
    }

    // §7 — chuyến, lịch, version
    @Test
    void tc05_tripItineraryVersion() throws Exception {
        String tripId = saved();
        String ok = body(1, P04, 1, "11:00", 60);

        MockHttpServletResponse stranger = send(add(tripId, TOKEN_USER_B, key(), ok));
        assertThat(stranger.getStatus()).isEqualTo(404);
        assertThat(code(stranger)).isEqualTo("TRIP_NOT_FOUND");
        MockHttpServletResponse none = add(createTrip(mvc, TOKEN_USER_A), ok);
        assertThat(none.getStatus()).isEqualTo(404);
        assertThat(code(none)).isEqualTo("ITINERARY_NOT_FOUND");
        // version sai được báo trước lỗi ở từng trường
        MockHttpServletResponse stale = add(tripId, body(7, HA_NOI_PLACE, 9, "9h", 1));
        assertThat(stale.getStatus()).isEqualTo(409);
        assertThat(code(stale)).isEqualTo("ITINERARY_VERSION_CONFLICT");
        assertThat((Integer) JsonPath.read(stale.getContentAsString(), "$.error.details.currentVersion")).isEqualTo(1);
    }

    // TC-06 · AC-T169-4
    @Test
    void tc06_sameKey_replayed_oneActivity() throws Exception {
        String tripId = saved();
        String key = key();
        String json = body(1, P04, 1, "11:00", 60);

        MockHttpServletResponse first = send(add(tripId, TOKEN_USER_A, key, json));
        MockHttpServletResponse again = send(add(tripId, TOKEN_USER_A, key, json));

        assertThat(first.getStatus()).isEqualTo(201);
        assertThat(again.getStatus()).isEqualTo(201);
        assertThat(again.getHeader(IdempotencyInterceptor.REPLAYED_HEADER)).isEqualTo("true");
        assertThat((Object) JsonPath.read(again.getContentAsString(), "$.data.changedActivityIds"))
                .isEqualTo(JsonPath.read(first.getContentAsString(), "$.data.changedActivityIds"));
        assertThat(activityRows(tripId)).isEqualTo(3);
        assertThat(version(itinerary(tripId), "$.data")).isEqualTo(2);
    }

    // TC-06 · AC-T169-4 — cùng key chồng nhau
    @Test
    void tc06_sameKeyConcurrent_oneActivity() throws Exception {
        String tripId = saved();
        String key = key();

        List<MockHttpServletResponse> r = overlapping(add(tripId, TOKEN_USER_A, key, body(1, P04, 1, "11:00", 60)),
                add(tripId, TOKEN_USER_A, key, body(1, P04, 1, "11:00", 60)), false);

        assertThat(r.get(0).getStatus()).isEqualTo(201);
        assertThat(r.get(1).getStatus()).isEqualTo(409);
        assertThat(code(r.get(1))).isEqualTo("COMMON_IDEMPOTENCY_IN_PROGRESS");
        assertThat(activityRows(tripId)).isEqualTo(3);
    }

    // TC-06 — hai máy cùng thêm với một version
    @Test
    void tc06_twoKeysSameVersionConcurrent_oneConflict() throws Exception {
        String tripId = saved();

        List<MockHttpServletResponse> r = overlapping(add(tripId, TOKEN_USER_A, key(), body(1, P04, 1, "11:00", 60)),
                add(tripId, TOKEN_USER_A, key(), body(1, P03_NO_DURATION, 2, null, null)), true);

        assertThat(r.get(0).getStatus()).isEqualTo(201);
        assertThat(r.get(1).getStatus()).isEqualTo(409);
        assertThat(code(r.get(1))).isEqualTo("ITINERARY_VERSION_CONFLICT");
        assertThat(activityRows(tripId)).isEqualTo(3);
        assertThat(suggestions(itinerary(tripId), "$.data")).isEmpty();
    }

    /**
     * Gửi {@code second} khi {@code first} đang dừng ngay trước commit và còn giữ khoá.
     *
     * @param secondWaits yêu cầu thứ hai phải chờ khoá chuyến; {@code false} ⇒ có kết quả ngay
     */
    List<MockHttpServletResponse> overlapping(MockHttpServletRequestBuilder first,
                                              MockHttpServletRequestBuilder second, boolean secondWaits)
            throws Exception {
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        faults.pauseBeforeCommit(inside, release);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<MockHttpServletResponse> a = pool.submit(() -> send(first));
            assertThat(inside.await(10, TimeUnit.SECONDS)).isTrue();
            Future<MockHttpServletResponse> b = pool.submit(() -> send(second));
            if (secondWaits) {
                Thread.sleep(300);
                assertThat(b.isDone()).isFalse();
            } else {
                b.get(10, TimeUnit.SECONDS);
            }
            release.countDown();
            return List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    // TC-07 · AC-T169-4
    @Test
    void tc07_crashBeforeCommit_nothingSaved_retryRuns() throws Exception {
        String tripId = saved();
        String key = key();
        String json = body(1, P04, 1, "11:00", 60);
        faults.crashBeforeCommit();

        assertThat(send(add(tripId, TOKEN_USER_A, key, json)).getStatus()).isEqualTo(500);
        assertThat(activityRows(tripId)).isEqualTo(2);
        assertThat(version(itinerary(tripId), "$.data")).isEqualTo(1);

        jdbc.update("UPDATE idempotency_key SET lease_until = now() - interval '1 second' WHERE idem_key = ?", key);
        assertThat(send(add(tripId, TOKEN_USER_A, key, json)).getStatus()).isEqualTo(201);
        assertThat(activityRows(tripId)).isEqualTo(3);
    }

    // TC-07 · AC-T169-4 — nơi đã lưu, chặng của ngày đó chưa tính
    @Test
    void tc07_crashAfterCommit_retryReplays() throws Exception {
        String tripId = saved();
        String key = key();
        String json = body(1, P04, 1, "11:00", 60);
        faults.crashAfterCommit();

        assertThat(send(add(tripId, TOKEN_USER_A, key, json)).getStatus()).isEqualTo(500);
        assertThat(activityRows(tripId)).isEqualTo(3);

        MockHttpServletResponse again = send(add(tripId, TOKEN_USER_A, key, json));

        assertThat(again.getStatus()).isEqualTo(201);
        assertThat(again.getHeader(IdempotencyInterceptor.REPLAYED_HEADER)).isEqualTo("true");
        assertThat(activityRows(tripId)).isEqualTo(3);
        String after = itinerary(tripId);
        assertThat(version(after, "$.data")).isEqualTo(2);
        assertThat((List<?>) JsonPath.read(after, "$.data.days[0].legs")).isEmpty();
    }

    // TC-08 · AC-T169-5
    @Test
    void tc08_routeSourceFails_stillSaved() throws Exception {
        String tripId = saved();
        doThrow(new IllegalStateException("nguồn tuyến lỗi")).when(legs).recalculate(any(), any(), anyInt(), any());

        MockHttpServletResponse r = add(tripId, body(1, P04, 1, "11:00", 60));

        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        assertThat(activitiesOf(r.getContentAsString(), "$.data.itinerary", 1, P04)).hasSize(1);
        assertThat(activitiesOf(itinerary(tripId), "$.data", 1, P04)).hasSize(1);
    }

    // TC-09 · AC-T169-6
    @Test
    void tc09_deleteSuggestion() throws Exception {
        String tripId = saved(suggestion(P04, "no_time_slot", 1), suggestion(P03_NO_DURATION, "visit_duration_unknown", 0));
        String id = suggestions(itinerary(tripId), "$.data").get(0).get("id").toString();

        for (String query : List.of("", "?version=", "?version=x")) {
            MockHttpServletResponse bad = send(remove(tripId, TOKEN_USER_A, id, query));
            assertThat(bad.getStatus()).as(query).isEqualTo(422);
            assertThat(code(bad)).isEqualTo("COMMON_VALIDATION_FAILED");
            assertThat(fieldErrors(bad)).containsExactly("version COMMON_VALIDATION_FAILED");
        }
        MockHttpServletResponse stranger = send(remove(tripId, TOKEN_USER_B, id, "?version=1"));
        assertThat(stranger.getStatus()).isEqualTo(404);
        assertThat(code(stranger)).isEqualTo("TRIP_NOT_FOUND");
        assertThat(suggestions(itinerary(tripId), "$.data")).hasSize(2);

        MockHttpServletResponse r = send(remove(tripId, TOKEN_USER_A, id, "?version=1"));
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        assertThat(version(r.getContentAsString(), "$.data")).isEqualTo(2);
        assertThat(suggestions(r.getContentAsString(), "$.data")).extracting(s -> JsonPath.read(s, "$.place.id"))
                .containsExactly(P03_NO_DURATION);

        MockHttpServletResponse stale = send(remove(tripId, TOKEN_USER_A, id, "?version=1"));
        assertThat(stale.getStatus()).isEqualTo(409);
        assertThat((Integer) JsonPath.read(stale.getContentAsString(), "$.error.details.currentVersion")).isEqualTo(2);
        for (String gone : List.of(id, "abc")) {
            MockHttpServletResponse missing = send(remove(tripId, TOKEN_USER_A, gone, "?version=2"));
            assertThat(missing.getStatus()).isEqualTo(404);
            assertThat(code(missing)).isEqualTo("ITINERARY_SUGGESTION_NOT_FOUND");
        }
        assertThat(version(itinerary(tripId), "$.data")).isEqualTo(2);
    }
}
