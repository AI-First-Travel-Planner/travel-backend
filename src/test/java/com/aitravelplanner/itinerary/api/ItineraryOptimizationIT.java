package com.aitravelplanner.itinerary.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.planner.application.PlannerItineraryPort;
import com.aitravelplanner.planner.domain.RetainedActivity;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.DA_NANG;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P04;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activitiesBody;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activity;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activityEdited;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.putActivities;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * TASK-071 §10 TC-09 → TC-13 — xem trước sắp lại cho bớt thời gian đi đường. Địa điểm mock nằm trên một đường chéo
 * theo số thứ tự (P01, P02, P04), nên ngày 2 đi P01 → P04 → P02 là đi vòng.
 */
@WebLayerTest
class ItineraryOptimizationIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlannerItineraryPort plannerItinerary;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    /** Ngày 1: a1 → a2; ngày 2: b1 (P01) → b2 (P04) → b3 (P02). Mỗi chặng đã lưu 30 phút. */
    record Saved(String tripId, Act a1, Act a2, Act b1, Act b2, Act b3) {
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andReturn().getResponse();
    }

    Saved saved() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        Act a1 = Act.of(1, P01, "09:00", "10:00");
        Act a2 = Act.of(1, P02, "11:00", "12:00");
        Act b1 = Act.of(2, P01, "09:00", "10:00");
        Act b2 = Act.of(2, P04, "10:30", "12:00");
        Act b3 = Act.of(2, P02, "13:00", "14:00");
        UUID opt = insertOption(jdbc, job, 1, "valid", List.of(a1, a2, b1, b2, b3));
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, opt)).getStatus())
                .isEqualTo(201);
        insertLeg(1, a1.id(), a2.id());
        insertLeg(2, b1.id(), b2.id());
        insertLeg(2, b2.id(), b3.id());
        return new Saved(tripId, a1, a2, b1, b2, b3);
    }

    void insertLeg(int dayIndex, UUID from, UUID to) {
        UUID dayId = jdbc.queryForObject("SELECT id FROM itinerary_day WHERE day_index = ?", UUID.class, dayIndex);
        jdbc.update("""
                INSERT INTO itinerary_leg (id, day_id, scope, from_activity_id, to_activity_id, from_destination_id,
                    to_destination_id, transport_mode, duration_minutes, distance_meters, source, is_estimate,
                    route_status)
                VALUES (?, ?, 'intracity', ?, ?, ?, ?, 'walking', 30, 3000, 'OpenStreetMap (Valhalla)', true,
                    'available')""",
                UUID.randomUUID(), dayId, from, to, UUID.fromString(DA_NANG), UUID.fromString(DA_NANG));
    }

    static MockHttpServletRequestBuilder optimize(String tripId, String token, String body) {
        return authed(post(ApiPaths.ITINERARY_TRIP_OPTIMIZATIONS, tripId), token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    static String body(int version) {
        return "{\"version\":" + version + ",\"goal\":\"less_travel_time\"}";
    }

    List<Map<String, Object>> rows() {
        return jdbc.queryForList("""
                SELECT a.id, a.start_time, a.end_time, a.is_manually_edited FROM itinerary_activity a
                ORDER BY a.id""");
    }

    List<UUID> legIds() {
        return jdbc.queryForList("SELECT id FROM itinerary_leg ORDER BY id", UUID.class);
    }

    @Test
    void tc09_firstDayToday_skipped_secondDayReordered_nothingWritten() throws Exception {
        Saved s = saved();
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        jdbc.update("UPDATE itinerary_day SET day_date = ? WHERE day_index = 1", today);
        jdbc.update("UPDATE itinerary_day SET day_date = ? WHERE day_index = 2", today.plusDays(1));
        List<Map<String, Object>> rowsBefore = rows();
        List<UUID> legsBefore = legIds();

        MockHttpServletResponse r = send(optimize(s.tripId(), TOKEN_USER_A, body(1)));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(r.getHeader("Idempotent-Replayed")).isNull();
        DocumentContext json = JsonPath.parse(r.getContentAsString());
        assertThat(json.read("$.data.baseVersion", Integer.class)).isEqualTo(1);
        assertThat(json.read("$.data.goal", String.class)).isEqualTo("less_travel_time");
        assertThat(json.read("$.data.outcome", String.class)).isEqualTo("improved");
        assertThat(json.read("$.data.days[0].status", String.class)).isEqualTo("skipped");
        assertThat(json.read("$.data.days[0].skipReason", String.class)).isEqualTo("not_upcoming");
        assertThat(json.read("$.data.days[0].travelMinutes", Object.class)).isNull();
        assertThat(json.read("$.data.days[0].activities", List.class)).isEmpty();
        assertThat(json.read("$.data.days[1].status", String.class)).isEqualTo("changed");
        assertThat(json.read("$.data.days[1].skipReason", Object.class)).isNull();
        assertThat(json.read("$.data.days[1].travelMinutes.before", Integer.class)).isEqualTo(60);
        int after = json.read("$.data.days[1].travelMinutes.after", Integer.class);
        assertThat(after).isLessThan(60);
        assertThat(json.read("$.data.travelMinutes.before", Integer.class)).isEqualTo(60);
        assertThat(json.read("$.data.travelMinutes.after", Integer.class)).isEqualTo(after);
        List<String> order = json.read("$.data.days[1].activities[*].activityId");
        assertThat(order).containsExactly(s.b1().id().toString(), s.b3().id().toString(), s.b2().id().toString());
        assertThat(json.read("$.data.days[1].activities[0].startTime", String.class)).isEqualTo("09:00");
        assertThat(json.read("$.data.days[1].activities[1].previousStartTime", String.class)).isEqualTo("13:00");
        assertThat(json.read("$.data.days[1].activities[2].previousStartTime", String.class)).isEqualTo("10:30");
        assertThat(json.read("$.data.days[1].activities[*].isHeld", List.class)).containsOnly(false);

        assertThat(rows()).isEqualTo(rowsBefore);
        assertThat(legIds()).isEqualTo(legsBefore);
        String itinerary = send(getItinerary(s.tripId(), TOKEN_USER_A)).getContentAsString();
        assertThat((Integer) JsonPath.read(itinerary, "$.data.version")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"version\":1}",
            "{\"goal\":\"less_travel_time\"}",
            "{\"version\":1,\"goal\":\"cheaper\"}",
            "{\"version\":\"1\",\"goal\":\"less_travel_time\"}",
            "{\"version\":1,\"goal\":1}"
    })
    void tc10_invalidBody_422(String json) throws Exception {
        Saved s = saved();

        MockHttpServletResponse r = send(optimize(s.tripId(), TOKEN_USER_A, json));

        assertThat(r.getStatus()).isEqualTo(422);
        assertThat((String) JsonPath.read(r.getContentAsString(), "$.error.code"))
                .isEqualTo("COMMON_VALIDATION_FAILED");
    }

    @Test
    void tc10_staleVersion_otherUsersTrip_noItinerary() throws Exception {
        Saved s = saved();

        MockHttpServletResponse stale = send(optimize(s.tripId(), TOKEN_USER_A, body(0)));
        assertThat(stale.getStatus()).isEqualTo(409);
        assertThat((String) JsonPath.read(stale.getContentAsString(), "$.error.code"))
                .isEqualTo("ITINERARY_VERSION_CONFLICT");
        assertThat((Integer) JsonPath.read(stale.getContentAsString(), "$.error.details.currentVersion"))
                .isEqualTo(1);

        MockHttpServletResponse foreign = send(optimize(s.tripId(), TOKEN_USER_B, body(1)));
        assertThat(foreign.getStatus()).isEqualTo(404);
        assertThat((String) JsonPath.read(foreign.getContentAsString(), "$.error.code"))
                .isEqualTo("TRIP_NOT_FOUND");

        String other = createTrip(mvc, TOKEN_USER_A);
        MockHttpServletResponse none = send(optimize(other, TOKEN_USER_A, body(1)));
        assertThat(none.getStatus()).isEqualTo(404);
        assertThat((String) JsonPath.read(none.getContentAsString(), "$.error.code"))
                .isEqualTo("ITINERARY_NOT_FOUND");
    }

    @Test
    void tc11_applyingResultWithPut_savesNewTimes() throws Exception {
        Saved s = saved();
        DocumentContext preview = JsonPath.parse(send(optimize(s.tripId(), TOKEN_USER_A, body(1)))
                .getContentAsString());
        assertThat(preview.read("$.data.days[0].status", String.class)).isEqualTo("unchanged");
        assertThat(preview.read("$.data.days[1].status", String.class)).isEqualTo("changed");
        String b3Start = preview.read("$.data.days[1].activities[1].startTime");
        String b3End = preview.read("$.data.days[1].activities[1].endTime");
        String b2Start = preview.read("$.data.days[1].activities[2].startTime");
        String b2End = preview.read("$.data.days[1].activities[2].endTime");

        MockHttpServletResponse r = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(1,
                List.of(activity(s.a1().id(), P01, "09:00", "10:00"), activity(s.a2().id(), P02, "11:00", "12:00")),
                List.of(activity(s.b1().id(), P01, "09:00", "10:00"), activity(s.b3().id(), P02, b3Start, b3End),
                        activity(s.b2().id(), P04, b2Start, b2End)))));

        assertThat(r.getStatus()).isEqualTo(200);
        DocumentContext saved = JsonPath.parse(r.getContentAsString());
        assertThat(saved.read("$.data.version", Integer.class)).isEqualTo(2);
        List<String> order = saved.read("$.data.days[1].activities[*].id");
        assertThat(order).containsExactly(s.b1().id().toString(), s.b3().id().toString(), s.b2().id().toString());
        assertThat(saved.read("$.data.days[1].activities[1].startTime", String.class)).isEqualTo(b3Start);
    }

    /** Hoạt động được giữ khi tạo lại lịch trình, theo địa điểm. */
    List<UUID> retainedPlaces(Saved s) {
        return plannerItinerary.retainedFor(UUID.fromString(s.tripId())).orElseThrow().stream()
                .map(RetainedActivity::placeId).toList();
    }

    /** Lưu lịch với ngày 2 theo kết quả xem trước; {@code version} 1 → 2. */
    void apply(Saved s) throws Exception {
        DocumentContext preview = JsonPath.parse(send(optimize(s.tripId(), TOKEN_USER_A, body(1)))
                .getContentAsString());
        MockHttpServletResponse r = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(1, day1(s),
                List.of(activity(s.b1().id(), P01, "09:00", "10:00"),
                        activity(s.b3().id(), P02, preview.read("$.data.days[1].activities[1].startTime"),
                                preview.read("$.data.days[1].activities[1].endTime")),
                        activity(s.b2().id(), P04, preview.read("$.data.days[1].activities[2].startTime"),
                                preview.read("$.data.days[1].activities[2].endTime"))))));
        assertThat(r.getStatus()).isEqualTo(200);
    }

    static List<String> day1(Saved s) {
        return List.of(activity(s.a1().id(), P01, "09:00", "10:00"), activity(s.a2().id(), P02, "11:00", "12:00"));
    }

    @Test
    void tc12_applyThenUndo_restoresTimesAndFlags_notRetainedOnRegenerate() throws Exception {
        Saved s = saved();
        List<Map<String, Object>> original = rows();
        apply(s);
        assertThat(retainedPlaces(s)).containsExactlyInAnyOrder(UUID.fromString(P02), UUID.fromString(P04));

        MockHttpServletResponse undo = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(2, day1(s),
                List.of(activityEdited(s.b1().id(), P01, "09:00", "10:00", "false"),
                        activityEdited(s.b2().id(), P04, "10:30", "12:00", "false"),
                        activityEdited(s.b3().id(), P02, "13:00", "14:00", "false")))));

        assertThat(undo.getStatus()).isEqualTo(200);
        assertThat(rows()).isEqualTo(original);
        DocumentContext json = JsonPath.parse(send(getItinerary(s.tripId(), TOKEN_USER_A)).getContentAsString());
        assertThat(json.read("$.data.version", Integer.class)).isEqualTo(3);
        assertThat(json.read("$.data.days[1].activities[*].startTime", List.class))
                .isEqualTo(List.of("09:00", "10:30", "13:00"));
        assertThat(json.read("$.data.days[1].activities[*].isManuallyEdited", List.class)).containsOnly(false);
        assertThat(retainedPlaces(s)).isEmpty();
    }

    @Test
    void tc12_undoWithoutFlag_keepsManuallyEdited() throws Exception {
        Saved s = saved();
        apply(s);

        MockHttpServletResponse undo = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(2, day1(s),
                List.of(activity(s.b1().id(), P01, "09:00", "10:00"), activity(s.b2().id(), P04, "10:30", "12:00"),
                        activity(s.b3().id(), P02, "13:00", "14:00")))));

        assertThat(undo.getStatus()).isEqualTo(200);
        assertThat(retainedPlaces(s)).containsExactlyInAnyOrder(UUID.fromString(P02), UUID.fromString(P04));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"abc\"", "\"false\"", "0", "{}"})
    void tc13_manuallyEditedWrongType_400_nothingSaved(String value) throws Exception {
        Saved s = saved();
        List<Map<String, Object>> before = rows();

        MockHttpServletResponse r = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(1, day1(s),
                List.of(activityEdited(s.b1().id(), P01, "09:00", "10:00", value),
                        activity(s.b2().id(), P04, "10:30", "12:00"),
                        activity(s.b3().id(), P02, "13:00", "14:00")))));

        assertThat(r.getStatus()).isEqualTo(400);
        assertThat((String) JsonPath.read(r.getContentAsString(), "$.error.code"))
                .isEqualTo("COMMON_BAD_REQUEST");
        assertThat(rows()).isEqualTo(before);
    }

    // TASK-170 TC-11 — nơi tự gõ không có toạ độ: bỏ qua ngày đó, không lỗi
    @Test
    void task170_tc11_manualPlace_dayWithoutRouteData() throws Exception {
        Saved s = saved();
        UUID manual = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary_custom_place (id, trip_id, destination_id, origin, kind, name, created_at) "
                        + "VALUES (?, ?, ?, 'user_manual', 'attraction', 'Quán bạn Tư', now())", manual,
                UUID.fromString(s.tripId()), UUID.fromString(DA_NANG));
        jdbc.update("UPDATE itinerary_activity SET place_id = ? WHERE id = ?", manual, s.b2().id());

        MockHttpServletResponse r = send(optimize(s.tripId(), TOKEN_USER_A, body(1)));

        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        assertThat((String) JsonPath.read(r.getContentAsString(), "$.data.days[1].status")).isEqualTo("skipped");
        assertThat((String) JsonPath.read(r.getContentAsString(), "$.data.days[1].skipReason"))
                .isEqualTo("route_data_missing");
    }
}
