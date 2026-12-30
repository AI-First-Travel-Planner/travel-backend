package com.aitravelplanner.routing.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** TASK-032 §10 TC-04 → TC-10 — {@code GET /routing/trips/{tripId}/itinerary/map} ({@code route-api.md} §2.1). */
@WebLayerTest
class ItineraryMapIT {

    static final String DA_NANG = "01900000-0000-7000-8000-000000000002";
    static final String P01 = "01900000-0000-7000-8000-0000000e0201";
    static final String P02 = "01900000-0000-7000-8000-0000000e0202";
    static final String P04 = "01900000-0000-7000-8000-0000000e0204";
    /** Địa điểm mock thiếu toạ độ ({@code MockPlaceSource} case 5). */
    static final String P05_NO_COORDS = "01900000-0000-7000-8000-0000000e0205";
    static final String POLY_1 = "_p~iF~ps|U_ulLnnqC";
    static final String POLY_2 = "_mqNvxq`@_ulLnnqC";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
        jdbc.update("DELETE FROM route_cache");
    }

    record Act(UUID id, int day, String placeId, String start, String end) {
        static Act of(int day, String placeId, String start, String end) {
            return new Act(UUID.randomUUID(), day, placeId, start, end);
        }
    }

    record Saved(String tripId, LocalDate start, Act a1, Act a2, Act a3, Act a4, Act b1, Act b2, UUID legA12,
                 UUID legA23, UUID legB12) {
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andReturn().getResponse();
    }

    MockHttpServletRequestBuilder map(String tripId, String token, String date) {
        MockHttpServletRequestBuilder b = get(ApiPaths.ROUTING_TRIP_ITINERARY_MAP, tripId)
                .header("Authorization", "Bearer " + token);
        return date == null ? b : b.param("date", date);
    }

    String createTrip(LocalDate start) throws Exception {
        String body = "{\"destinationIds\":[\"" + DA_NANG + "\"],\"startDate\":\"" + start + "\",\"endDate\":\""
                + start.plusDays(1) + "\",\"budgetVnd\":5000000,\"travelerCount\":2}";
        MockHttpServletResponse r = send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post(ApiPaths.TRIP_TRIPS).header("Authorization", "Bearer " + TOKEN_USER_A)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType("application/json").content(body));
        assertThat(r.getStatus()).isEqualTo(201);
        return JsonPath.read(r.getContentAsString(), "$.data.id");
    }

    static String activity(Act a, LocalDate date) {
        return "{\"id\":\"" + a.id() + "\",\"date\":\"" + date + "\",\"startTime\":\"" + a.start()
                + "\",\"endTime\":\"" + a.end() + "\",\"place\":{\"id\":\"" + a.placeId()
                + "\",\"type\":\"attraction\"},\"isPinned\":false,\"isManuallyEdited\":false,\"warnings\":[]}";
    }

    /** Chặng nội thành đúng shape {@code PlanOptionSnapshotFactory} (TASK-032 FR-T032-2). */
    static String leg(UUID id, Act from, Act to, String routeStatus, String polyline) {
        return "{\"id\":\"" + id + "\",\"scope\":\"intracity\",\"fromActivityId\":\"" + from.id()
                + "\",\"toActivityId\":\"" + to.id() + "\",\"fromDestinationId\":\"" + DA_NANG
                + "\",\"toDestinationId\":\"" + DA_NANG + "\",\"transportMode\":\"motorbike\","
                + "\"duration\":{\"minutes\":12,\"status\":\"known\"},\"distance\":{\"meters\":3000,\"status\":\"known\"},"
                + "\"cost\":{\"amountVnd\":null,\"status\":\"unknown\"},"
                + "\"source\":{\"name\":\"Vietmap\",\"isEstimate\":true,\"updatedAt\":null},"
                + "\"routeStatus\":\"" + routeStatus + "\",\"encodedPolyline\":"
                + (polyline == null ? "null" : "\"" + polyline + "\"") + "}";
    }

    static String intercityLeg() {
        return "{\"id\":\"" + UUID.randomUUID() + "\",\"scope\":\"intercity\",\"fromActivityId\":null,"
                + "\"toActivityId\":null,\"fromDestinationId\":\"" + DA_NANG + "\",\"toDestinationId\":\"" + DA_NANG
                + "\",\"transportMode\":null,\"duration\":{\"minutes\":null,\"status\":\"unknown\"},"
                + "\"distance\":{\"meters\":null,\"status\":\"unknown\"},\"cost\":{\"amountVnd\":null,\"status\":\"unknown\"},"
                + "\"source\":{\"name\":\"Chưa có dữ liệu\",\"isEstimate\":true,\"updatedAt\":null},"
                + "\"routeStatus\":\"unavailable\"}";
    }

    /**
     * Ngày 1: a1 (P01) → a2 (P02) → a3 (P05, thiếu toạ độ) → a4 (P04); chặng a1→a2 có đường vẽ, a2→a3 và a3→a4
     * không có; thêm một chặng liên tỉnh. Ngày 2: b1 (P02) → b2 (P04), chặng có đường vẽ. Đã chọn phương án.
     */
    Saved saved() throws Exception {
        LocalDate start = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
        String tripId = createTrip(start);
        UUID job = UUID.randomUUID();
        jdbc.update("INSERT INTO plan_job (id, trip_id, kind, status, created_at) VALUES (?, ?, 'initial', "
                + "'succeeded', now())", job, UUID.fromString(tripId));
        // Thứ tự trong bản chụp cố ý xáo: endpoint xếp theo giờ.
        Act a1 = Act.of(1, P01, "08:00", "09:00");
        Act a2 = Act.of(1, P02, "09:30", "10:30");
        Act a3 = Act.of(1, P05_NO_COORDS, "11:00", "12:00");
        Act a4 = Act.of(1, P04, "13:00", "14:00");
        Act b1 = Act.of(2, P02, "09:00", "10:00");
        Act b2 = Act.of(2, P04, "11:00", "12:00");
        UUID legA12 = UUID.randomUUID();
        UUID legA23 = UUID.randomUUID();
        UUID legA34 = UUID.randomUUID();
        UUID legB12 = UUID.randomUUID();
        LocalDate d2 = start.plusDays(1);
        String day1 = "{\"date\":\"" + start + "\",\"dayIndex\":1,\"destinationId\":\"" + DA_NANG
                + "\",\"isIntercityTravelDay\":false,\"activities\":[" + String.join(",", activity(a3, start),
                activity(a1, start), activity(a4, start), activity(a2, start)) + "],\"legs\":["
                + String.join(",", intercityLeg(), leg(legA12, a1, a2, "available", POLY_1),
                leg(legA23, a2, a3, "unavailable", null), leg(legA34, a3, a4, "unavailable", null))
                + "],\"diningOptions\":[]}";
        String day2 = "{\"date\":\"" + d2 + "\",\"dayIndex\":2,\"destinationId\":\"" + DA_NANG
                + "\",\"isIntercityTravelDay\":false,\"activities\":[" + activity(b1, d2) + "," + activity(b2, d2)
                + "],\"legs\":[" + leg(legB12, b1, b2, "available", POLY_2) + "],\"diningOptions\":[]}";
        String snapshot = "{\"violations\":[],\"calendarDays\":2,\"timezone\":\"Asia/Ho_Chi_Minh\",\"days\":["
                + day1 + "," + day2 + "],\"unscheduledSuggestions\":[],\"lodgingOptions\":[],\"costEstimate\":{}}";
        UUID opt = UUID.randomUUID();
        jdbc.update("INSERT INTO plan_option (id, job_id, rank, kind, snapshot, created_at) "
                + "VALUES (?, ?, 1, 'valid', ?::jsonb, now())", opt, job, snapshot);
        MockHttpServletResponse r = send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post(ApiPaths.ITINERARY_TRIP_SELECTION, tripId).header("Authorization", "Bearer " + TOKEN_USER_A)
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType("application/json")
                .content("{\"jobId\":\"" + job + "\",\"optionId\":\"" + opt + "\"}"));
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        return new Saved(tripId, start, a1, a2, a3, a4, b1, b2, legA12, legA23, legB12);
    }

    @Test
    void tc04_selectedOption_mapHasPointsInOrderAndStoredPolylines() throws Exception {
        Saved s = saved();

        MockHttpServletResponse r = send(map(s.tripId(), TOKEN_USER_A, null));

        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        String json = r.getContentAsString();
        assertThat((String) JsonPath.read(json, "$.data.tripId")).isEqualTo(s.tripId());
        assertThat((String) JsonPath.read(json, "$.data.polylineEncoding")).isEqualTo("polyline5");
        Integer version = jdbc.queryForObject("SELECT version FROM itinerary WHERE trip_id = ?", Integer.class,
                UUID.fromString(s.tripId()));
        assertThat((Integer) JsonPath.read(json, "$.data.itineraryVersion")).isEqualTo(version);
        assertThat((List<String>) JsonPath.read(json, "$.data.days[*].date"))
                .containsExactly(s.start().toString(), s.start().plusDays(1).toString());

        assertThat((List<String>) JsonPath.read(json, "$.data.days[0].points[*].activityId")).containsExactly(
                s.a1().id().toString(), s.a2().id().toString(), s.a4().id().toString());
        assertThat((List<Integer>) JsonPath.read(json, "$.data.days[0].points[*].order")).containsExactly(1, 2, 4);
        assertThat((String) JsonPath.read(json, "$.data.days[0].points[0].placeId")).isEqualTo(P01);
        assertThat((String) JsonPath.read(json, "$.data.days[0].points[0].type")).isEqualTo("attraction");
        assertThat((String) JsonPath.read(json, "$.data.days[0].points[0].name")).isNotBlank();
        assertThat((Object) JsonPath.read(json, "$.data.days[0].points[0].coordinates.lat")).isNotNull();
        assertThat((Object) JsonPath.read(json, "$.data.days[0].points[0].coordinates.lng")).isNotNull();

        Map<String, Object> seg0 = JsonPath.read(json, "$.data.days[0].segments[0]");
        assertThat(seg0).containsEntry("legId", s.legA12().toString())
                .containsEntry("fromActivityId", s.a1().id().toString())
                .containsEntry("toActivityId", s.a2().id().toString())
                .containsEntry("status", "available").containsEntry("encodedPolyline", POLY_1);
        assertThat((List<String>) JsonPath.read(json, "$.data.days[1].segments[*].encodedPolyline"))
                .containsExactly(POLY_2);
    }

    @Test
    void tc04_intercityLegNotInSegments() throws Exception {
        Saved s = saved();

        String json = send(map(s.tripId(), TOKEN_USER_A, null)).getContentAsString();

        assertThat((List<String>) JsonPath.read(json, "$.data.days[0].segments[*].legId")).hasSize(3)
                .contains(s.legA12().toString(), s.legA23().toString());
    }

    @Test
    void tc05_routeCacheOverwrittenAfterSave_mapKeepsStoredPolyline() throws Exception {
        Saved s = saved();
        jdbc.update("""
                INSERT INTO route_cache (from_place_id, to_place_id, profile, data_version, from_lat, from_lng, to_lat,
                    to_lng, status, duration_seconds, distance_meters, encoded_polyline, created_at)
                VALUES (?, ?, 'motor_scooter', 'vietmap-route-v4', 16.0, 108.2, 16.1, 108.3, 'available', 1500, 9000,
                    'OTHER_POLYLINE', now())""", UUID.fromString(P01), UUID.fromString(P02));

        String json = send(map(s.tripId(), TOKEN_USER_A, null)).getContentAsString();

        assertThat((String) JsonPath.read(json, "$.data.days[0].segments[0].encodedPolyline")).isEqualTo(POLY_1);
    }

    @Test
    void tc06_placeWithoutCoordinates_isUnlocatable_orderShared_adjacentSegmentsUnavailable() throws Exception {
        Saved s = saved();

        String json = send(map(s.tripId(), TOKEN_USER_A, null)).getContentAsString();

        List<Map<String, Object>> unloc = JsonPath.read(json, "$.data.days[0].unlocatable");
        assertThat(unloc).hasSize(1);
        assertThat(unloc.get(0)).containsEntry("order", 3).containsEntry("activityId", s.a3().id().toString())
                .containsEntry("placeId", P05_NO_COORDS).doesNotContainKey("coordinates");
        Map<String, Object> seg1 = JsonPath.read(json, "$.data.days[0].segments[1]");
        assertThat(seg1).containsEntry("legId", s.legA23().toString()).containsEntry("status", "unavailable")
                .containsEntry("encodedPolyline", null);
        assertThat((List<String>) JsonPath.read(json, "$.data.days[0].segments[*].status"))
                .containsExactly("available", "unavailable", "unavailable");
    }

    @Test
    void tc07_legSavedWithoutPolyline_isUnavailable() throws Exception {
        Saved s = saved();
        jdbc.update("UPDATE itinerary_leg SET encoded_polyline = NULL WHERE id = ?", s.legB12());

        String json = send(map(s.tripId(), TOKEN_USER_A, null)).getContentAsString();

        Map<String, Object> seg = JsonPath.read(json, "$.data.days[1].segments[0]");
        assertThat(seg).containsEntry("status", "unavailable").containsEntry("encodedPolyline", null);
    }

    @Test
    void tc08_dateFilter() throws Exception {
        Saved s = saved();

        String json = send(map(s.tripId(), TOKEN_USER_A, s.start().plusDays(1).toString())).getContentAsString();

        assertThat((List<String>) JsonPath.read(json, "$.data.days[*].date"))
                .containsExactly(s.start().plusDays(1).toString());
    }

    @Test
    void tc08_dateOutsideItinerary_or_malformed_422() throws Exception {
        Saved s = saved();

        for (String date : List.of(s.start().plusDays(5).toString(), "abc")) {
            MockHttpServletResponse r = send(map(s.tripId(), TOKEN_USER_A, date));
            assertThat(r.getStatus()).as(date).isEqualTo(422);
            String json = r.getContentAsString();
            assertThat((String) JsonPath.read(json, "$.error.code")).isEqualTo("ROUTING_DATE_NOT_IN_ITINERARY");
            assertThat((String) JsonPath.read(json, "$.error.details.fieldErrors[0].field")).isEqualTo("date");
        }
    }

    @Test
    void tc09_noItinerary_404() throws Exception {
        String tripId = createTrip(LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10));

        MockHttpServletResponse r = send(map(tripId, TOKEN_USER_A, null));

        assertThat(r.getStatus()).isEqualTo(404);
        assertThat((String) JsonPath.read(r.getContentAsString(), "$.error.code")).isEqualTo("ITINERARY_NOT_FOUND");
    }

    @Test
    void tc09_otherUsersTrip_404_and_noToken_401() throws Exception {
        Saved s = saved();

        MockHttpServletResponse other = send(map(s.tripId(), TOKEN_USER_B, null));
        assertThat(other.getStatus()).isEqualTo(404);
        assertThat((String) JsonPath.read(other.getContentAsString(), "$.error.code")).isEqualTo("TRIP_NOT_FOUND");
        assertThat(send(get(ApiPaths.ROUTING_TRIP_ITINERARY_MAP, s.tripId())).getStatus()).isEqualTo(401);
    }

    @Test
    void tc10_mapDoesNotComputeRoutes() throws Exception {
        Saved s = saved();
        int before = jdbc.queryForObject("SELECT count(*) FROM route_cache", Integer.class);

        assertThat(send(map(s.tripId(), TOKEN_USER_A, null)).getStatus()).isEqualTo(200);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM route_cache", Integer.class)).isEqualTo(before);
    }

    // TASK-170 TC-10 — nơi ghim có trên bản đồ, nơi tự gõ nằm trong danh sách không định vị được
    @Test
    void task170_tc10_customPlaces_pinnedOnMap_manualUnlocatable() throws Exception {
        Saved s = saved();
        UUID pinned = customPlace(s.tripId(), "user_pinned", "Nhà cô Ba", 16.0471, 108.2067);
        UUID manual = customPlace(s.tripId(), "user_manual", "Quán bạn Tư", null, null);
        jdbc.update("UPDATE itinerary_activity SET place_id = ? WHERE id = ?", pinned, s.b1().id());
        jdbc.update("UPDATE itinerary_activity SET place_id = ? WHERE id = ?", manual, s.b2().id());

        MockHttpServletResponse r = send(map(s.tripId(), TOKEN_USER_A, null));

        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        Map<String, Object> point = JsonPath.read(r.getContentAsString(), "$.data.days[1].points[0]");
        assertThat(point).containsEntry("placeId", pinned.toString()).containsEntry("name", "Nhà cô Ba");
        assertThat((Object) JsonPath.read(r.getContentAsString(), "$.data.days[1].points[0].coordinates.lat"))
                .isEqualTo(16.0471);
        assertThat((List<String>) JsonPath.read(r.getContentAsString(), "$.data.days[1].unlocatable[*].placeId"))
                .containsExactly(manual.toString());
    }

    UUID customPlace(String tripId, String origin, String name, Double lat, Double lng) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary_custom_place (id, trip_id, destination_id, origin, kind, name, lat, lng, "
                        + "created_at) VALUES (?, ?, ?, ?, 'attraction', ?, ?, ?, now())", id, UUID.fromString(tripId),
                UUID.fromString(DA_NANG), origin, name, lat, lng);
        return id;
    }
}
