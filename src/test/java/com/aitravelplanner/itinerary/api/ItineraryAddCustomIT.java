package com.aitravelplanner.itinerary.api;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.aitravelplanner.assistant.application.ReplyRunner;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyFaults;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.integrations.ai.AssistantModel;
import com.aitravelplanner.integrations.routes.RouteProvider;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.integrations.routes.RouteUnavailableException;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryAddIT.code;
import static com.aitravelplanner.itinerary.api.ItineraryAddIT.date;
import static com.aitravelplanner.itinerary.api.ItineraryAddIT.fieldErrors;
import static com.aitravelplanner.itinerary.api.ItineraryAddIT.key;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.DA_NANG;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P07_LODGING;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activitiesBody;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activity;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.count;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.putActivities;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.start;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** TASK-172 §10 — thêm nơi tự gõ tên, nơi ghim trên bản đồ, hoàn tác ({@code itinerary-api.md} §2.8, §2.11). */
@WebLayerTest
class ItineraryAddCustomIT {

    static final String HOI_AN = "01900000-0000-7000-8000-000000000003";
    /** Tên giữ dấu cách hai đầu như người dùng gõ. */
    static final String PINNED_NAME = " Nhà cô Ba ";
    static final String ADDRESS = "K123/45 Đường Thử Nghiệm";
    static final String LAT = "16.0471234";
    static final String LNG = "108.2067891";
    static final String TYPED_NAME = "Homestay Mây";
    static final String[] PRIVATE = {PINNED_NAME.trim(), ADDRESS, LAT, LNG, TYPED_NAME};
    static final String PINNED = "{\"name\":\"" + PINNED_NAME + "\",\"kind\":\"dining\",\"address\":\"" + ADDRESS
            + "\",\"coordinates\":{\"lat\":" + LAT + ",\"lng\":" + LNG + "}}";
    static final String TYPED = "{\"name\":\"" + TYPED_NAME + "\",\"kind\":\"lodging\"}";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    IdempotencyFaults faults;

    @Autowired
    ReplyRunner runner;

    @Autowired
    AssistantModel model;

    @Autowired
    ObjectMapper json;

    @MockitoSpyBean
    RouteProvider routes;

    @BeforeEach
    @AfterEach
    void clean() {
        faults.clear();
        reset(routes);
        ReflectionTestUtils.setField(runner, "model", model);
        jdbc.update("DELETE FROM community_shared_trip");
        TestData.reset(jdbc);
        jdbc.update("DELETE FROM route_cache");
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andReturn().getResponse();
    }

    String send(MockHttpServletRequestBuilder b, int status) throws Exception {
        MockHttpServletResponse r = send(b);
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(status);
        return r.getContentAsString();
    }

    static MockHttpServletRequestBuilder posted(MockHttpServletRequestBuilder b, String token, String key, String body) {
        return authed(b, token).header(IdempotencyInterceptor.HEADER, key).contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    /** Lịch version 1: ngày 1 ở Đà Nẵng có P01 09:00–10:00, ngày 2 ở Hội An có P02 14:00–15:00; chỗ ở P07. */
    String saved(String token) throws Exception {
        String trip = "{\"destinationIds\":[\"" + DA_NANG + "\",\"" + HOI_AN + "\"],\"startDate\":\"" + start()
                + "\",\"endDate\":\"" + start().plusDays(1) + "\",\"budgetVnd\":9000000,\"travelerCount\":2}";
        String tripId = JsonPath.read(send(posted(post(ApiPaths.TRIP_TRIPS), token, key(), trip), 201), "$.data.id");
        UUID job = insertJob(jdbc, tripId, "succeeded");
        UUID option = insertOption(jdbc, job, 1, "valid", List.of(Act.of(1, P01, "09:00", "10:00"),
                Act.of(2, P02, "14:00", "15:00")), List.of(), P07_LODGING, null);
        jdbc.update("UPDATE plan_option SET snapshot = jsonb_set(snapshot, '{days,1,destinationId}', to_jsonb(?::text)) "
                + "WHERE id = ?", HOI_AN, option);
        send(select(tripId, token, key(), job, option), 201);
        return tripId;
    }

    static String body(int version, String source, String custom, int day, String start, Integer minutes) {
        return "{\"itineraryVersion\":" + version + ",\"source\":\"" + source + "\",\"custom\":" + custom
                + ",\"date\":\"" + date(day) + "\",\"startTime\":" + (start == null ? "null" : "\"" + start + "\"")
                + ",\"durationMinutes\":" + minutes + "}";
    }

    MockHttpServletRequestBuilder add(String tripId, String token, String key, String body) {
        return posted(post(ApiPaths.ITINERARY_TRIP_ACTIVITIES, tripId), token, key, body);
    }

    String added(String tripId, String body) throws Exception {
        return send(add(tripId, TOKEN_USER_A, key(), body), 201);
    }

    String itinerary(String tripId) throws Exception {
        return send(getItinerary(tripId, TOKEN_USER_A), 200);
    }

    static Map<String, Object> only(String json, String path) {
        List<Map<String, Object>> found = JsonPath.read(json, path);
        assertThat(found).as(path).hasSize(1);
        return found.get(0);
    }

    static Map<String, Object> customActivity(String json, String root, int day) {
        return only(json, root + ".days[" + (day - 1) + "].activities[?(@.place.origin != 'catalog')]");
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> placeOf(Map<String, Object> row) {
        return (Map<String, Object>) row.get("place");
    }

    static void assertPinned(Map<String, Object> place, String destinationId) {
        assertThat(place).containsEntry("name", PINNED_NAME).containsEntry("type", "dining")
                .containsEntry("address", ADDRESS).containsEntry("origin", "user_pinned")
                .containsEntry("source", "Người dùng thêm").containsEntry("destinationId", destinationId);
        Map<?, ?> at = (Map<?, ?>) place.get("coordinates");
        assertThat(new BigDecimal(at.get("lat").toString())).isEqualByComparingTo(LAT);
        assertThat(new BigDecimal(at.get("lng").toString())).isEqualByComparingTo(LNG);
    }

    static void assertTyped(Map<String, Object> place, String destinationId) {
        assertThat(place).containsEntry("name", TYPED_NAME).containsEntry("type", "lodging")
                .containsEntry("address", null).containsEntry("origin", "user_manual")
                .containsEntry("coordinates", null).containsEntry("destinationId", destinationId);
    }

    int customRows(String tripId) {
        return count(jdbc, "SELECT count(*) FROM itinerary_custom_place WHERE trip_id = ?", UUID.fromString(tripId));
    }

    static int version(String json) {
        return JsonPath.read(json, "$.data.version");
    }

    /** Danh sách hoạt động của một ngày để gửi lại bằng {@code PUT}; {@code asNew} ⇒ gửi như hoạt động mới. */
    static List<String> again(String itinerary, int day, boolean asNew, String... withoutPlaces) {
        List<Map<String, Object>> rows = JsonPath.read(itinerary, "$.data.days[" + (day - 1) + "].activities");
        List<String> out = new ArrayList<>();
        for (Map<String, Object> a : rows) {
            String place = placeOf(a).get("id").toString();
            if (!List.of(withoutPlaces).contains(place)) {
                boolean custom = !"catalog".equals(placeOf(a).get("origin"));
                out.add(activity(asNew && custom ? null : a.get("id"), place, a.get("startTime").toString(),
                        a.get("endTime").toString()));
            }
        }
        return out;
    }

    // TC-01 · AC-T172-1
    @Test
    void tc01_withTime_savedInItinerary() throws Exception {
        String tripId = saved(TOKEN_USER_A);
        doReturn(RouteResult.available(600, 3_000, "_p~iF~ps|U")).when(routes).route(any(), any(), any(), any(), any());

        String first = added(tripId, body(1, "manual", TYPED, 2, "09:00", 30));

        Map<String, Object> typed = customActivity(first, "$.data.itinerary", 2);
        assertThat(typed).containsEntry("startTime", "09:00").containsEntry("endTime", "09:30")
                .containsEntry("isManuallyEdited", true).containsEntry("isPinned", false);
        assertThat((List<?>) typed.get("warnings")).isEmpty();
        assertTyped(placeOf(typed), HOI_AN);
        assertThat((List<Object>) JsonPath.read(first, "$.data.changedActivityIds")).containsExactly(typed.get("id"));
        assertThat((Object) JsonPath.read(first, "$.data.unscheduledSuggestionId")).isNull();

        String second = added(tripId, body(2, "pinned", PINNED, 1, "11:00", 90));

        Map<String, Object> pinned = customActivity(second, "$.data.itinerary", 1);
        assertThat(pinned).containsEntry("startTime", "11:00").containsEntry("endTime", "12:30");
        assertPinned(placeOf(pinned), DA_NANG);
        Map<String, Object> leg = only(second, "$.data.itinerary.days[0].legs[?(@.scope == 'intracity')]");
        assertThat(leg).containsEntry("toActivityId", pinned.get("id"));
        assertThat((Map<String, Object>) leg.get("duration")).containsEntry("status", "known");
        assertThat((Boolean) JsonPath.read(second, "$.data.itinerary.costEstimate.isIncomplete")).isTrue();
        assertThat(count(jdbc, "SELECT count(*) FROM route_cache")).isZero();

        String after = itinerary(tripId);
        assertThat(version(after)).isEqualTo(3);
        assertPinned(placeOf(customActivity(after, "$.data", 1)), DA_NANG);
        assertTyped(placeOf(customActivity(after, "$.data", 2)), HOI_AN);
        assertThat(customRows(tripId)).isEqualTo(2);
    }

    // TC-02 · AC-T172-1
    @Test
    void tc02_noTimeOrNoDuration_unscheduled() throws Exception {
        String tripId = saved(TOKEN_USER_A);

        String first = added(tripId, body(1, "manual", TYPED, 2, null, 30));
        String second = added(tripId, body(2, "pinned", PINNED, 1, "11:00", null));

        Map<String, Object> typed = only(first, "$.data.itinerary.unscheduledSuggestions[*]");
        assertThat(typed).containsEntry("reason", "user_added").containsEntry("date", date(2))
                .containsEntry("id", JsonPath.read(first, "$.data.unscheduledSuggestionId"));
        assertTyped(placeOf(typed), HOI_AN);
        assertThat((List<?>) JsonPath.read(first, "$.data.changedActivityIds")).isEmpty();
        Map<String, Object> pinned = only(second, "$.data.itinerary.unscheduledSuggestions[?(@.id == '"
                + JsonPath.read(second, "$.data.unscheduledSuggestionId") + "')]");
        assertPinned(placeOf(pinned), DA_NANG);
        assertThat((List<?>) JsonPath.read(itinerary(tripId), "$.data.unscheduledSuggestions")).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT unscheduled_suggestions::text FROM itinerary WHERE trip_id = ?",
                String.class, UUID.fromString(tripId))).doesNotContain(PRIVATE);
    }

    // AC-T172-2 — bảng §6.1 đủ ở CustomPlaceInputTest; đây kiểm đường API và không lưu gì
    @Test
    void tc03_invalid_nothingSaved() throws Exception {
        String tripId = saved(TOKEN_USER_A);

        MockHttpServletResponse bad = send(add(tripId, TOKEN_USER_A, key(), body(1, "manual",
                PINNED.replace(PINNED_NAME, "\u00a0").replace(ADDRESS, "\\u0000"), 9, "9h", 1)));
        assertThat(bad.getStatus()).isEqualTo(422);
        assertThat(code(bad)).isEqualTo("ITINERARY_VALIDATION_FAILED");
        assertThat(fieldErrors(bad)).containsExactlyInAnyOrder("custom.name ITINERARY_CUSTOM_PLACE_INVALID",
                "custom.address ITINERARY_CUSTOM_PLACE_INVALID", "custom.coordinates ITINERARY_CUSTOM_PLACE_INVALID",
                "date ITINERARY_DAYS_MISMATCH", "startTime ITINERARY_TIME_FORMAT_INVALID",
                "durationMinutes ITINERARY_DURATION_OUT_OF_RANGE");
        assertThat(bad.getContentAsString()).doesNotContain(PRIVATE);

        MockHttpServletResponse late = send(add(tripId, TOKEN_USER_A, key(), body(1, "manual", TYPED, 1, "23:30", 30)));
        assertThat(fieldErrors(late)).containsExactly("durationMinutes ITINERARY_ACTIVITY_CROSSES_MIDNIGHT");
        MockHttpServletResponse none = send(add(tripId, TOKEN_USER_A, key(), body(1, "pinned", "null", 1, null, null)));
        assertThat(none.getStatus()).isEqualTo(422);
        assertThat(code(none)).isEqualTo("COMMON_VALIDATION_FAILED");
        assertThat(fieldErrors(none)).containsExactly("custom COMMON_VALIDATION_FAILED");
        MockHttpServletResponse stale = send(add(tripId, TOKEN_USER_A, key(), body(7, "manual", TYPED, 1, null, null)));
        assertThat(code(stale)).isEqualTo("ITINERARY_VERSION_CONFLICT");
        MockHttpServletResponse stranger = send(add(tripId, TOKEN_USER_B, key(), body(1, "manual", TYPED, 1, null, null)));
        assertThat(code(stranger)).isEqualTo("TRIP_NOT_FOUND");

        assertThat(customRows(tripId)).isZero();
        assertThat(version(itinerary(tripId))).isEqualTo(1);
    }

    // Độ dài tối đa đếm theo ký tự Unicode vẫn vừa cột của CSDL
    @Test
    void tc03_longestNameAndAddress_saved() throws Exception {
        String tripId = saved(TOKEN_USER_A);
        String name = "🏠".repeat(100);
        String address = "🏠".repeat(200);

        String r = added(tripId, body(1, "manual", "{\"name\":\"" + name + "\",\"kind\":\"attraction\",\"address\":\""
                + address + "\",\"coordinates\":null}", 1, "11:00", 5));

        assertThat(placeOf(customActivity(r, "$.data.itinerary", 1))).containsEntry("name", name)
                .containsEntry("address", address);
    }

    // TC-04 · AC-T172-3
    @Test
    void tc04_sameKey_onePlace_twoKeys_twoPlaces() throws Exception {
        String tripId = saved(TOKEN_USER_A);
        String key = key();
        String body = body(1, "manual", TYPED, 1, "11:00", 30);

        String first = send(add(tripId, TOKEN_USER_A, key, body), 201);
        MockHttpServletResponse again = send(add(tripId, TOKEN_USER_A, key, body));

        assertThat(again.getStatus()).isEqualTo(201);
        assertThat(again.getHeader(IdempotencyInterceptor.REPLAYED_HEADER)).isEqualTo("true");
        assertThat((Object) JsonPath.read(again.getContentAsString(), "$.data.changedActivityIds"))
                .isEqualTo(JsonPath.read(first, "$.data.changedActivityIds"));
        assertThat(customRows(tripId)).isEqualTo(1);

        added(tripId, body(2, "manual", TYPED, 1, "13:00", 30));

        assertThat(customRows(tripId)).isEqualTo(2);
        List<String> ids = JsonPath.read(itinerary(tripId),
                "$.data.days[0].activities[?(@.place.origin == 'user_manual')].place.id");
        assertThat(ids).hasSize(2).doesNotHaveDuplicates();
    }

    // TC-04 · AC-T172-3
    @Test
    void tc04_crashBeforeCommit_noPlace_retryRuns() throws Exception {
        String tripId = saved(TOKEN_USER_A);
        String key = key();
        String body = body(1, "pinned", PINNED, 1, "11:00", 30);
        faults.crashBeforeCommit();

        send(add(tripId, TOKEN_USER_A, key, body), 500);

        assertThat(customRows(tripId)).isZero();
        assertThat(version(itinerary(tripId))).isEqualTo(1);
        jdbc.update("UPDATE idempotency_key SET lease_until = now() - interval '1 second' WHERE idem_key = ?", key);
        send(add(tripId, TOKEN_USER_A, key, body), 201);
        assertThat(customRows(tripId)).isEqualTo(1);
    }

    // TC-05 · AC-T172-4
    @Test
    void tc05_removedThenPutBack_samePlace() throws Exception {
        String tripId = saved(TOKEN_USER_A);
        added(tripId, body(1, "pinned", PINNED, 1, "11:00", 90));
        String before = itinerary(tripId);
        String place = placeOf(customActivity(before, "$.data", 1)).get("id").toString();

        String removed = send(putActivities(tripId, TOKEN_USER_A,
                activitiesBody(2, again(before, 1, false, place), again(before, 2, false))), 200);
        assertThat(removed).doesNotContain(place);
        String undone = send(putActivities(tripId, TOKEN_USER_A,
                activitiesBody(3, again(before, 1, true), again(before, 2, false))), 200);

        Map<String, Object> back = customActivity(undone, "$.data", 1);
        assertThat(back).containsEntry("startTime", "11:00").containsEntry("endTime", "12:30");
        assertThat(placeOf(back)).containsEntry("id", place);
        assertPinned(placeOf(back), DA_NANG);
        assertThat(customRows(tripId)).isEqualTo(1);
    }

    // TC-05 · AC-T172-4 — cả dòng còn và dòng đã bỏ khỏi "Chưa xếp giờ"; điểm đến theo ngày mới
    @Test
    void tc05_unscheduledPutIntoItinerary_samePlace() throws Exception {
        String tripId = saved(TOKEN_USER_A);
        String typed = JsonPath.read(added(tripId, body(1, "manual", TYPED, 1, null, null)),
                "$.data.unscheduledSuggestionId");
        String pinned = JsonPath.read(added(tripId, body(2, "pinned", PINNED, 1, null, null)),
                "$.data.unscheduledSuggestionId");
        String before = send(authed(delete(ItineraryAddIT.SUGGESTION + "?version=3", tripId, pinned), TOKEN_USER_A), 200);
        assertThat(before).doesNotContain(pinned);
        List<String> day1 = again(before, 1, false);
        day1.add(activity(null, typed, "11:00", "11:30"));
        List<String> day2 = again(before, 2, false);
        day2.add(activity(null, pinned, "16:00", "17:00"));

        String r = send(putActivities(tripId, TOKEN_USER_A, activitiesBody(4, day1, day2)), 200);

        assertThat(placeOf(customActivity(r, "$.data", 1))).containsEntry("id", typed);
        assertTyped(placeOf(customActivity(r, "$.data", 1)), DA_NANG);
        assertThat(placeOf(customActivity(r, "$.data", 2))).containsEntry("id", pinned);
        assertPinned(placeOf(customActivity(r, "$.data", 2)), HOI_AN);
        assertThat((List<?>) JsonPath.read(r, "$.data.unscheduledSuggestions")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT destination_id::text FROM itinerary_custom_place WHERE id = ?",
                String.class, UUID.fromString(pinned))).isEqualTo(HOI_AN);
    }

    // TC-06 · AC-T172-5
    @Test
    void tc06_placeOfAnotherTrip_orInMealsAndLodging_notAllowed() throws Exception {
        String tripId = saved(TOKEN_USER_A);
        String own = JsonPath.read(added(tripId, body(1, "pinned", PINNED, 1, null, null)),
                "$.data.unscheduledSuggestionId");
        String stay = JsonPath.read(added(tripId, body(2, "manual", TYPED, 1, null, null)),
                "$.data.unscheduledSuggestionId");
        String sameOwner = JsonPath.read(added(saved(TOKEN_USER_A), body(1, "manual", TYPED, 1, null, null)),
                "$.data.unscheduledSuggestionId");
        String otherOwner = JsonPath.read(send(add(saved(TOKEN_USER_B), TOKEN_USER_B, key(),
                body(1, "manual", TYPED, 1, null, null)), 201), "$.data.unscheduledSuggestionId");
        String before = itinerary(tripId);
        String unchanged = activitiesBody(3, again(before, 1, false), again(before, 2, false));
        List<String> bodies = new ArrayList<>();
        for (String foreign : List.of(sameOwner, otherOwner)) {
            List<String> day1 = again(before, 1, false);
            day1.add(activity(null, foreign, "11:00", "12:00"));
            bodies.add(activitiesBody(3, day1, again(before, 2, false)));
        }
        bodies.add(unchanged.replaceFirst("\"activities\":", "\"meals\":[{\"meal\":\"lunch\",\"selectedPlaceIds\":[\""
                + own + "\"],\"alternativePlaceIds\":[]}],\"activities\":"));
        bodies.add(unchanged.substring(0, unchanged.length() - 1) + ",\"lodgingOptions\":[{\"destinationId\":\""
                + DA_NANG + "\",\"placeIds\":[\"" + stay + "\"]}]}");

        for (String body : bodies) {
            MockHttpServletResponse r = send(putActivities(tripId, TOKEN_USER_A, body));

            assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(422);
            assertThat(fieldErrors(r)).singleElement().asString().endsWith(" ITINERARY_PLACE_NOT_ALLOWED");
            assertThat(r.getContentAsString()).doesNotContain(PRIVATE);
        }
        assertThat((Object) JsonPath.read(itinerary(tripId), "$.data.days"))
                .isEqualTo(JsonPath.read(before, "$.data.days"));
        assertThat(version(itinerary(tripId))).isEqualTo(3);
    }

    /** Tạo lại lịch qua API, chờ xong (tối đa 20 giây); trả các phương án. */
    String regenerate(String tripId) throws Exception {
        String job = JsonPath.read(send(posted(post(ApiPaths.PLANNER_TRIP_PLAN_JOBS, tripId), TOKEN_USER_A, key(), "{}"),
                202), "$.data.id");
        long deadline = System.currentTimeMillis() + 20_000;
        while (true) {
            String body = send(authed(get(ApiPaths.PLANNER_PLAN_JOB_BY_ID, job), TOKEN_USER_A), 200);
            String status = JsonPath.read(body, "$.data.status");
            if (!status.equals("queued") && !status.equals("running")) {
                assertThat(status).as(body).isEqualTo("succeeded");
                return send(authed(get(ApiPaths.PLANNER_PLAN_JOB_OPTIONS, job), TOKEN_USER_A), 200);
            }
            assertThat(System.currentTimeMillis()).as(body).isLessThan(deadline);
            Thread.sleep(100);
        }
    }

    /** Bảng còn dữ liệu riêng ở bất kỳ cột nào, kể cả jsonb. */
    List<String> tablesWithPrivateData() {
        List<String> found = new ArrayList<>();
        for (String table : jdbc.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = 'public'",
                String.class)) {
            for (String secret : PRIVATE) {
                if (count(jdbc, "SELECT count(*) FROM \"" + table + "\" t WHERE position(? in t::text) > 0", secret) > 0) {
                    found.add(table);
                    break;
                }
            }
        }
        return found;
    }

    // TC-07 · AC-T172-6
    @Test
    void tc07_tripDeleted_noPrivateDataAnywhere_sameKeyNotFound() throws Exception {
        String tripId = saved(TOKEN_USER_A);
        String key = key();
        String body = body(1, "pinned", PINNED, 1, "18:00", 90);
        send(add(tripId, TOKEN_USER_A, key, body), 201);
        added(tripId, body(2, "manual", TYPED, 2, null, null));
        regenerate(tripId);
        assertThat(tablesWithPrivateData()).contains("itinerary_custom_place", "idempotency_key");

        send(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, tripId), TOKEN_USER_A), 200);

        assertThat(tablesWithPrivateData()).isEmpty();
        MockHttpServletResponse again = send(add(tripId, TOKEN_USER_A, key, body));
        assertThat(again.getStatus()).isEqualTo(404);
        assertThat(code(again)).isEqualTo("TRIP_NOT_FOUND");
        assertThat(tablesWithPrivateData()).isEmpty();
    }

    // TC-08 · AC-T172-7
    @Test
    void tc08_nothingPrivateLogged() throws Exception {
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        Logger app = (Logger) LoggerFactory.getLogger("com.aitravelplanner");
        Level before = app.getLevel();
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        root.addAppender(logs);
        app.setLevel(Level.DEBUG);
        try {
            String tripId = saved(TOKEN_USER_A);
            added(tripId, body(1, "pinned", PINNED, 1, "11:00", 90));
            String ok = body(2, "pinned", PINNED, 1, "13:00", 30);
            assertThat(send(add(tripId, TOKEN_USER_A, key(), ok.replace("\"pinned\"", "\"manual\""))).getStatus())
                    .isEqualTo(422);
            for (String broken : List.of(ok.substring(0, ok.length() - 1), ok.replace("\"" + PINNED_NAME + "\"",
                    PINNED_NAME.trim()), ok.replace(LAT, LAT + "x"))) {
                MockHttpServletResponse r = send(add(tripId, TOKEN_USER_A, key(), broken));
                assertThat(r.getStatus()).isEqualTo(400);
                assertThat(r.getContentAsString()).doesNotContain(PRIVATE);
            }
            doThrow(new RouteUnavailableException("down")).when(routes).route(any(), any(), any(), any(), any());
            added(tripId, ok);
            faults.crashBeforeCommit();
            send(add(tripId, TOKEN_USER_A, key(), body(3, "manual", TYPED, 1, "15:00", 30)), 500);
        } finally {
            app.setLevel(before);
            root.detachAppender(logs);
        }
        List<String> lines = List.copyOf(logs.list).stream().map(e -> e.getFormattedMessage()
                + (e.getThrowableProxy() == null ? "" : ThrowableProxyUtil.asString(e.getThrowableProxy()))).toList();
        assertThat(lines).anyMatch(l -> l.contains("added activity"))
                .anyMatch(l -> l.contains("route provider unavailable"))
                .allSatisfy(l -> assertThat(l).doesNotContain(PRIVATE));
    }

    // TC-09 — kiểm lại TASK-171, TASK-179 với nơi thêm qua API
    @Test
    void tc09_sharedAssistantRegenerate_nothingLeaks() throws Exception {
        String tripId = saved(TOKEN_USER_A);
        String place = placeOf(customActivity(added(tripId, body(1, "pinned", PINNED, 1, "18:00", 90)),
                "$.data.itinerary", 1)).get("id").toString();

        String shared = JsonPath.read(send(authed(put(ApiPaths.COMMUNITY_TRIP_SHARE, tripId), TOKEN_USER_A)
                .contentType(MediaType.APPLICATION_JSON).content("{\"level\":\"public\"}"), 200), "$.data.sharedTripId");
        for (String token : List.of(TOKEN_USER_A, TOKEN_USER_B)) {
            String view = send(authed(get(ApiPaths.COMMUNITY_SHARED_TRIP, shared), token), 200);
            assertThat(view).doesNotContain(PRIVATE).doesNotContain(place);
            assertThat((Integer) JsonPath.read(view, "$.data.activityCount")).isEqualTo(2);
        }

        AtomicReference<AssistantModel.Request> asked = new AtomicReference<>();
        ReflectionTestUtils.setField(runner, "model", (AssistantModel) r -> {
            asked.set(r);
            return new AssistantModel.Reply(AssistantModel.Outcome.ANSWER, "Mình xem rồi nhé.", List.of(), List.of());
        });
        String reply = JsonPath.read(send(posted(post(ApiPaths.ASSISTANT_MESSAGES), TOKEN_USER_A, key(),
                "{\"conversationId\":null,\"tripId\":\"" + tripId + "\",\"text\":\"Ngày 1 có gì?\"}"), 202),
                "$.data.reply.id");
        String status = "pending";
        for (int i = 0; i < 200 && status.equals("pending"); i++) {
            Thread.sleep(25);
            status = JsonPath.read(send(authed(get(ApiPaths.ASSISTANT_MESSAGE, reply), TOKEN_USER_A), 200),
                    "$.data.status");
        }
        assertThat(status).isEqualTo("completed");
        assertThat(asked.get().trip().days().get(0).activities()).hasSize(2);
        assertThat(json.writeValueAsString(asked.get())).doesNotContain(PRIVATE).doesNotContain(place);

        String options = regenerate(tripId);
        assertThat((List<String>) JsonPath.read(options, "$.data[*].days[*].activities[*].place.id")).contains(place);
        assertThat(jdbc.queryForObject("SELECT string_agg(g::text, ' ') FROM generation_run g", String.class))
                .isNotBlank().doesNotContain(PRIVATE).doesNotContain(place);
    }
}
