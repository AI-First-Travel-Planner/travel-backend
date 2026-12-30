package com.aitravelplanner.itinerary.api;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.itinerary.application.ItineraryService;
import com.aitravelplanner.itinerary.application.ItineraryView;
import com.aitravelplanner.itinerary.application.SharedItineraryReader;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P07_LODGING;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P09_DINING;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.count;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOptionWithDining;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.patchTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;

/** TASK-016 · FR-T016-4, 6, 7 · AC-T016-7 → 10 — {@code GET /itinerary/trips/{tripId}/itinerary}. */
@WebLayerTest
class ItineraryQueryIT {

    static final AccountRef USER_A = new AccountRef(MockAccountSeeder.USER_A_ID);

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ItineraryService itineraries;

    @Autowired
    SharedItineraryReader sharedItineraries;

    @Autowired
    TripService trips;

    @Autowired
    EntityManagerFactory entityManagers;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andReturn().getResponse();
    }

    /** Chọn phương án: ngày 1 P01 09:00–10:00 (vé 120.000), ngày 2 P02 09:00–10:00 (vé 50.000, giờ chưa biết). */
    record Saved(String tripId, Act day1, Act day2, String selectBody) {
    }

    Saved saved() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        Act a1 = Act.of(1, P01, "09:00", "10:00");
        Act a2 = Act.of(2, P02, "09:00", "10:00");
        UUID opt = insertOption(jdbc, job, 1, "valid", List.of(a1, a2));
        MockHttpServletResponse r = send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, opt));
        assertThat(r.getStatus()).isEqualTo(201);
        return new Saved(tripId, a1, a2, r.getContentAsString());
    }

    static Map<String, Object> category(String json, String name) {
        List<Map<String, Object>> c = JsonPath.read(json, "$.data.costEstimate.categories[?(@.category == '" + name
                + "')]");
        assertThat(c).hasSize(1);
        return c.get(0);
    }

    @Test
    void get_returnsSameItineraryAsSelected_allFields() throws Exception {
        Saved s = saved();

        MockHttpServletResponse r = send(getItinerary(s.tripId(), TOKEN_USER_A));

        assertThat(r.getStatus()).isEqualTo(200);
        String json = r.getContentAsString();
        assertThat((Object) JsonPath.read(json, "$.data.days")).isEqualTo(JsonPath.read(s.selectBody(), "$.data.days"));
        assertThat((Integer) JsonPath.read(json, "$.data.version")).isEqualTo(1);
        Map<String, Object> day = JsonPath.read(json, "$.data.days[0]");
        assertThat(day.keySet()).containsExactlyInAnyOrder("date", "dayIndex", "destinationId",
                "isIntercityTravelDay", "activities", "legs", "diningOptions");
        Map<String, Object> act = JsonPath.read(json, "$.data.days[0].activities[0]");
        assertThat(act.keySet()).containsExactlyInAnyOrder("id", "date", "startTime", "endTime", "place", "isPinned",
                "isManuallyEdited", "warnings", "note", "budgetVnd", "backup");
        assertThat(act.get("id")).isEqualTo(s.day1().id().toString());
        assertThat((List<String>) JsonPath.read(json, "$.data.days[1].activities[0].warnings[*].type"))
                .containsExactly("opening_hours_unknown");
        assertThat((String) JsonPath.read(json, "$.data.days[1].date"))
                .isEqualTo(ItineraryTestSupport.start().plusDays(1).toString());
        Map<String, Object> cost = JsonPath.read(json, "$.data.costEstimate");
        assertThat(cost.keySet()).containsExactlyInAnyOrder("isEstimate", "totalVnd", "budgetVnd", "isOverBudget",
                "overBudgetVnd", "isIncomplete", "excludesIntercityTransport", "notIncluded", "travelerCountUsed",
                "isTravelerCountAssumed", "categories", "calculatedAt");
        assertThat(category(json, "attraction_tickets").get("amountVnd")).isEqualTo(340000);
        assertThat((Integer) JsonPath.read(json, "$.data.costEstimate.budgetVnd")).isEqualTo(9000000);
    }

    String savedWithStay(String lodgingPlaceId, String diningPlaceId) throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        UUID opt = insertOption(jdbc, job, 1, "valid", List.of(Act.of(1, P01, "09:00", "10:00")), List.of(),
                lodgingPlaceId, diningPlaceId);
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, opt)).getStatus())
                .isEqualTo(201);
        return tripId;
    }

    /** TASK-028 TC-10: lựa chọn đi theo vào lịch trình; chi phí tính theo lựa chọn hạng 1 khi đọc. */
    @Test
    void tc10_stayChoicesKept_costUsesTopChoicePrices() throws Exception {
        String tripId = savedWithStay(P07_LODGING, P09_DINING);

        String json = send(getItinerary(tripId, TOKEN_USER_A)).getContentAsString();

        assertThat((String) JsonPath.read(json, "$.data.lodgingOptions[0].choices[0].place.id")).isEqualTo(P07_LODGING);
        assertThat((String) JsonPath.read(json, "$.data.days[1].diningOptions[0].place.id")).isEqualTo(P09_DINING);
        // 2 người = 1 phòng × 1 đêm × 600.000; TASK-080: một quán ⇒ trưa, chưa có quán tối:
        // 2 ngày × 2 người × (trưa 80.000 + sáng 80.000), partial.
        assertThat(category(json, "lodging").get("amountVnd")).isEqualTo(600000);
        assertThat(category(json, "lodging").get("status")).isEqualTo("known");
        assertThat(category(json, "dining").get("amountVnd")).isEqualTo(640000);
        assertThat(category(json, "dining").get("status")).isEqualTo("partial");
    }

    /**
     * TASK-043 TC-11d: quán cà phê đứng hạng 1, quán ăn hạng 2 mang {@code isUsedForCost} ⇒ chi phí ăn uống theo quán ăn
     * hạng 2 (Q6), không theo hạng 1.
     */
    @Test
    void task043_tc11d_costUsesChoiceMarkedUsedForCost_notRankOne() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        String dining = "{\"rank\":1,\"place\":{\"id\":\"01900000-0000-7000-8000-0000000eff99\",\"type\":\"dining\"},"
                + "\"isUsedForCost\":false},{\"rank\":2,\"place\":{\"id\":\"" + P09_DINING
                + "\",\"type\":\"dining\"},\"isUsedForCost\":true}";
        UUID opt = insertOptionWithDining(jdbc, job, 1, "valid", List.of(Act.of(1, P01, "09:00", "10:00")), List.of(),
                null, dining);
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, opt)).getStatus())
                .isEqualTo(201);

        String json = send(getItinerary(tripId, TOKEN_USER_A)).getContentAsString();

        assertThat((String) JsonPath.read(json, "$.data.days[0].diningOptions[1].place.id")).isEqualTo(P09_DINING);
        // TASK-080: dòng cũ ⇒ quán thứ nhất (không còn trong dữ liệu) là trưa, P09 là tối; isUsedForCost cũ bị bỏ qua.
        // 2 ngày × 2 người × (tối 80.000 + sáng 80.000), trưa thiếu giá ⇒ partial.
        assertThat(category(json, "dining").get("amountVnd")).isEqualTo(640000);
        assertThat(category(json, "dining").get("status")).isEqualTo("partial");
    }

    /**
     * TASK-080 TC-08: lịch lưu trước v0.13 có 2 quán ăn (80.000 và chưa có giá) và 1 cà phê ⇒ trưa, tối, cà phê, đúng
     * {@code isSelected}; tiền ăn theo công thức mới. Dữ liệu mẫu không có quán 100.000/200.000 nên dùng quán có sẵn.
     */
    @Test
    void task080_tc08_legacyRows_mealsDerived_costByNewFormula() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        String dining = "{\"rank\":1,\"place\":{\"id\":\"" + P09_DINING + "\",\"name\":\"Quán ăn mẫu 02-09\","
                + "\"type\":\"dining\"},\"isUsedForCost\":true},"
                + "{\"rank\":2,\"place\":{\"id\":\"01900000-0000-7000-8000-0000000eff98\",\"name\":\"Cà phê mẫu\","
                + "\"type\":\"dining\"},\"isUsedForCost\":false},"
                + "{\"rank\":3,\"place\":{\"id\":\"01900000-0000-7000-8000-0000000e0210\",\"name\":\"Quán ăn mẫu 02-10\","
                + "\"type\":\"dining\"},\"isUsedForCost\":false}";
        UUID opt = insertOptionWithDining(jdbc, job, 1, "valid", List.of(Act.of(1, P01, "09:00", "10:00")), List.of(),
                null, dining);
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, opt)).getStatus())
                .isEqualTo(201);

        String json = send(getItinerary(tripId, TOKEN_USER_A)).getContentAsString();

        List<Map<String, Object>> day = JsonPath.read(json, "$.data.days[0].diningOptions");
        assertThat(day).extracting(r -> r.get("meal")).containsExactly("lunch", "dinner", "cafe");
        assertThat(day).extracting(r -> r.get("isSelected")).containsExactly(true, true, true);
        assertThat(day).extracting(r -> r.get("isUsedForCost")).containsExactly(true, true, false);
        // 2 ngày × 2 người × (trưa 80.000 + sáng 80.000); tối chưa có giá ⇒ partial; không cộng cà phê.
        assertThat(category(json, "dining").get("amountVnd")).isEqualTo(640000);
        assertThat(category(json, "dining").get("status")).isEqualTo("partial");
    }

    /** TASK-028 TC-11: địa điểm của lựa chọn không còn trong dữ liệu ⇒ vẫn 200, khoản đó không có giá. */
    @Test
    void tc11_choicePlaceMissing_200_costUnknown() throws Exception {
        String tripId = savedWithStay(null, "01900000-0000-7000-8000-0000000eff99");

        MockHttpServletResponse r = send(getItinerary(tripId, TOKEN_USER_A));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(category(r.getContentAsString(), "dining").get("status")).isEqualTo("unknown");
        assertThat(category(r.getContentAsString(), "dining").get("amountVnd")).isNull();
    }

    @Test
    void travelerCountChanged_costRecalculated_activitiesKept() throws Exception {
        Saved s = saved();
        assertThat(send(patchTrip(s.tripId(), TOKEN_USER_A, "{\"version\":1,\"travelerCount\":4}")).getStatus())
                .isEqualTo(200);

        String json = send(getItinerary(s.tripId(), TOKEN_USER_A)).getContentAsString();

        assertThat((Integer) JsonPath.read(json, "$.data.costEstimate.travelerCountUsed")).isEqualTo(4);
        assertThat(category(json, "attraction_tickets").get("amountVnd")).isEqualTo(680000);
        assertThat((Object) JsonPath.read(json, "$.data.days")).isEqualTo(JsonPath.read(s.selectBody(), "$.data.days"));
        assertThat((Boolean) JsonPath.read(json, "$.data.mismatch.isMismatched")).isFalse();
    }

    @Test
    void datesChanged_mismatchTrue_daysKept() throws Exception {
        Saved s = saved();
        String start = ItineraryTestSupport.start().plusDays(3).toString();
        String end = ItineraryTestSupport.start().plusDays(4).toString();
        assertThat(send(patchTrip(s.tripId(), TOKEN_USER_A, "{\"version\":1,\"startDate\":\"" + start
                + "\",\"endDate\":\"" + end + "\"}")).getStatus()).isEqualTo(200);

        String json = send(getItinerary(s.tripId(), TOKEN_USER_A)).getContentAsString();

        assertThat((Boolean) JsonPath.read(json, "$.data.mismatch.isMismatched")).isTrue();
        assertThat((List<String>) JsonPath.read(json, "$.data.mismatch.reasons")).containsExactly("dates_changed");
        assertThat((String) JsonPath.read(json, "$.data.days[0].date"))
                .isEqualTo(ItineraryTestSupport.start().toString());
    }

    @Test
    void notSelected_404ItineraryNotFound_otherUser_404TripNotFound() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        MockHttpServletResponse r = send(getItinerary(tripId, TOKEN_USER_A));
        assertThat(r.getStatus()).isEqualTo(404);
        assertThat((String) JsonPath.read(r.getContentAsString(), "$.error.code")).isEqualTo("ITINERARY_NOT_FOUND");

        Saved s = saved();
        r = send(getItinerary(s.tripId(), TOKEN_USER_B));
        assertThat(r.getStatus()).isEqualTo(404);
        assertThat((String) JsonPath.read(r.getContentAsString(), "$.error.code")).isEqualTo("TRIP_NOT_FOUND");
    }

    @Test
    void deleteTrip_removesItinerary() throws Exception {
        Saved s = saved();
        assertThat(send(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, s.tripId()), TOKEN_USER_A)).getStatus())
                .isEqualTo(200);
        assertThat(count(jdbc, "SELECT count(*) FROM itinerary WHERE trip_id = ?", UUID.fromString(s.tripId())))
                .isZero();
        assertThat(count(jdbc, "SELECT count(*) FROM itinerary_day")).isZero();
    }

    /** TASK-038 TC-07: lịch trình một điểm đến, không có chặng liên tỉnh ⇒ cờ {@code false}. */
    @Test
    void task038_tc07_noIntercityLeg_flagFalse() throws Exception {
        Saved s = saved();

        String json = send(getItinerary(s.tripId(), TOKEN_USER_A)).getContentAsString();

        assertThat((Boolean) JsonPath.read(json, "$.data.costEstimate.excludesIntercityTransport")).isFalse();
    }

    /**
     * TASK-038 TC-06: lịch trình có chặng liên tỉnh chưa có tiền ⇒ cờ {@code true}, {@code isIncomplete = true}; tổng,
     * vượt ngân sách, "chưa gồm" như trước khi có chặng.
     */
    @Test
    void task038_tc06_unpricedIntercityLeg_flagTrue_totalsUnchanged() throws Exception {
        Saved s = saved();
        String before = send(getItinerary(s.tripId(), TOKEN_USER_A)).getContentAsString();
        UUID dayId = jdbc.queryForObject("SELECT id FROM itinerary_day WHERE day_index = 2", UUID.class);
        UUID destination = jdbc.queryForObject("SELECT destination_id FROM itinerary_day WHERE id = ?", UUID.class,
                dayId);
        jdbc.update("""
                INSERT INTO itinerary_leg (id, day_id, scope, from_destination_id, to_destination_id, transport_mode,
                    duration_minutes, distance_meters, cost_vnd, source, is_estimate, route_status)
                VALUES (?, ?, 'intercity', ?, ?, 'plane', 80, 630000, NULL, 'Vietnam Airlines', true, 'unavailable')""",
                UUID.randomUUID(), dayId, destination, destination);

        String json = send(getItinerary(s.tripId(), TOKEN_USER_A)).getContentAsString();

        assertThat((Boolean) JsonPath.read(json, "$.data.costEstimate.excludesIntercityTransport")).isTrue();
        assertThat((Boolean) JsonPath.read(json, "$.data.costEstimate.isIncomplete")).isTrue();
        for (String field : List.of("totalVnd", "overBudgetVnd", "isOverBudget", "notIncluded", "categories")) {
            Object was = JsonPath.read(before, "$.data.costEstimate." + field);
            Object now = JsonPath.read(json, "$.data.costEstimate." + field);
            assertThat(now).as(field).isEqualTo(was);
        }
    }

    /**
     * TASK-162 TC-17: chuyến 2 ngày, giờ đi 15:00, ngày 1 chỉ có quán tối. Bật cờ thì ngày 1 thêm bữa sáng, bữa trưa thiếu
     * giá; giờ các hoạt động không đổi. Tắt cờ thì chi phí trở lại như cũ.
     */
    @Test
    void task162_tc17_flagOn_savedItineraryCountsAllMealsOfFirstDay() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        assertThat(send(patchTrip(tripId, TOKEN_USER_A, "{\"version\":1,\"departureTime\":\"15:00\"}")).getStatus())
                .isEqualTo(200);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        String place = "\"place\":{\"id\":\"" + P09_DINING + "\",\"type\":\"dining\"},\"isSelected\":true,"
                + "\"isUsedForCost\":true}";
        String lunch = "{\"rank\":1,\"meal\":\"lunch\"," + place;
        String dinner = "{\"rank\":2,\"meal\":\"dinner\"," + place;
        UUID opt = insertOptionWithDining(jdbc, job, 1, "valid", List.of(Act.of(1, P01, "16:00", "17:00")), List.of(),
                P07_LODGING, lunch + "," + dinner);
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, opt)).getStatus())
                .isEqualTo(201);
        assertThat(jdbc.update("UPDATE itinerary_day SET dining_options = ?::jsonb WHERE day_index = 1",
                "[" + dinner + "]")).isEqualTo(1);

        String off = send(getItinerary(tripId, TOKEN_USER_A)).getContentAsString();
        String on;
        itineraries.setDaySpread(true);
        try {
            on = send(getItinerary(tripId, TOKEN_USER_A)).getContentAsString();
        } finally {
            itineraries.setDaySpread(false);
        }

        // 2 người × 80.000: tối ngày 1, ba bữa ngày 2.
        assertThat(category(off, "dining").get("amountVnd")).isEqualTo(640000);
        assertThat(category(off, "dining").get("status")).isEqualTo("known");
        assertThat(category(on, "dining").get("amountVnd")).isEqualTo(800000);
        assertThat(category(on, "dining").get("status")).isEqualTo("partial");
        assertThat((Boolean) JsonPath.read(on, "$.data.costEstimate.isIncomplete")).isTrue();
        assertThat((Object) JsonPath.read(on, "$.data.days")).isEqualTo(JsonPath.read(off, "$.data.days"));
        String again = send(getItinerary(tripId, TOKEN_USER_A)).getContentAsString();
        assertThat((Object) JsonPath.read(again, "$.data.costEstimate.categories"))
                .isEqualTo(JsonPath.read(off, "$.data.costEstimate.categories"));
    }

    /** Lịch đã lưu của TASK-163: chuyến 2 ngày, mỗi ngày có quán trưa và quán tối 80.000/người; job chưa có giờ chạy. */
    record Generated(String tripId, UUID jobId) {
    }

    Generated generated() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        String place = "\"place\":{\"id\":\"" + P09_DINING + "\",\"type\":\"dining\"},\"isSelected\":true,"
                + "\"isUsedForCost\":true}";
        UUID opt = insertOptionWithDining(jdbc, job, 1, "valid", List.of(Act.of(1, P01, "16:00", "17:00")), List.of(),
                P07_LODGING, "{\"rank\":1,\"meal\":\"lunch\"," + place + ",{\"rank\":2,\"meal\":\"dinner\"," + place);
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, opt)).getStatus())
                .isEqualTo(201);
        return new Generated(tripId, job);
    }

    /** Giờ địa phương của ngày 1 đã lưu. */
    static OffsetDateTime firstDayAt(String time) {
        return ItineraryTestSupport.start().atTime(LocalTime.parse(time)).atOffset(ZoneOffset.ofHours(7));
    }

    void jobRan(UUID jobId, OffsetDateTime created, OffsetDateTime started, OffsetDateTime finished) {
        assertThat(jdbc.update("UPDATE plan_job SET created_at = ?, started_at = ?, finished_at = ? WHERE id = ?",
                created, started, finished, jobId)).isEqualTo(1);
    }

    void selectedAt(String tripId, OffsetDateTime at) {
        assertThat(jdbc.update("UPDATE itinerary SET selected_at = ? WHERE trip_id = ?", at, UUID.fromString(tripId)))
                .isEqualTo(1);
    }

    <T> T withDaySpread(Callable<T> read) throws Exception {
        itineraries.setDaySpread(true);
        try {
            return read.call();
        } finally {
            itineraries.setDaySpread(false);
        }
    }

    /** Tiền ăn khi bật cờ. 2 người × 80.000 mỗi bữa: đủ hai ngày 960.000, ngày 1 chỉ có bữa tối 640.000. */
    Object diningWithDaySpread(String tripId) throws Exception {
        MockHttpServletResponse r = withDaySpread(() -> send(getItinerary(tripId, TOKEN_USER_A)));
        assertThat(r.getStatus()).isEqualTo(200);
        return category(r.getContentAsString(), "dining").get("amountVnd");
    }

    /** Số lần đọc {@code plan_job} trong lúc chạy {@code read}. */
    long planJobReads(Callable<?> read) throws Exception {
        Statistics stats = entityManagers.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            read.call();
            return Arrays.stream(stats.getQueries()).filter(q -> q.contains("PlanJobEntity") || q.contains("plan_job"))
                    .mapToLong(q -> stats.getQueryStatistics(q).getExecutionCount()).sum();
        } finally {
            stats.setStatisticsEnabled(false);
            stats.clear();
        }
    }

    /** TASK-163 TC-03: lịch không có job, chọn vào ngày 1 ⇒ tính theo giờ đi, giờ về, vẫn trả lịch. */
    @Test
    void task163_tc03_noJob_mealsByTripHours() throws Exception {
        Generated g = generated();
        selectedAt(g.tripId(), firstDayAt("15:05"));
        jdbc.update("DELETE FROM plan_job WHERE id = ?", g.jobId());

        assertThat(diningWithDaySpread(g.tripId())).isEqualTo(960000);
    }

    /** TASK-163 §6.2: {@code started_at} trống ⇒ coi như không tìm được, không lấy lần tạo cũ hơn. */
    @Test
    void task163_startedAtMissing_mealsByTripHours() throws Exception {
        Generated g = generated();
        UUID older = insertJob(jdbc, g.tripId(), "succeeded");
        jobRan(older, firstDayAt("14:00"), firstDayAt("14:00"), firstDayAt("14:01"));
        jobRan(g.jobId(), firstDayAt("15:00"), null, firstDayAt("15:01"));
        selectedAt(g.tripId(), firstDayAt("15:05"));

        assertThat(diningWithDaySpread(g.tripId())).isEqualTo(960000);
    }

    /** TASK-163 TC-06: khung ngày 1 tính từ {@code started_at} 13:10, không từ {@code created_at} 12:50. */
    @Test
    void task163_tc06_usesStartedAt_notCreatedAt() throws Exception {
        Generated g = generated();
        jobRan(g.jobId(), firstDayAt("12:50"), firstDayAt("13:10"), firstDayAt("13:11"));
        selectedAt(g.tripId(), firstDayAt("13:15"));

        assertThat(diningWithDaySpread(g.tripId())).isEqualTo(640000);
    }

    /** TASK-163 TC-07: {@code finished_at} hơn {@code selected_at} 0,4 ms trong cùng mili giây ⇒ vẫn tìm được job. */
    @Test
    void task163_tc07_finishedInSameMillisecondAsSelected_jobFound() throws Exception {
        Generated g = generated();
        OffsetDateTime selected = firstDayAt("15:01").plusNanos(123_000_000);
        jobRan(g.jobId(), firstDayAt("15:00"), firstDayAt("15:00"), selected.plusNanos(400_000));
        selectedAt(g.tripId(), selected);

        assertThat(diningWithDaySpread(g.tripId())).isEqualTo(640000);
    }

    /** TASK-163 TC-08: đổi ngày đi sau khi chọn ⇒ vẫn so với ngày 1 đã lưu của lịch. */
    @Test
    void task163_tc08_tripDatesChanged_comparesWithSavedFirstDay() throws Exception {
        Generated g = generated();
        jobRan(g.jobId(), firstDayAt("15:00"), firstDayAt("15:00"), firstDayAt("15:01"));
        selectedAt(g.tripId(), firstDayAt("15:05"));
        assertThat(send(patchTrip(g.tripId(), TOKEN_USER_A, "{\"version\":1,\"startDate\":\""
                + ItineraryTestSupport.start().plusDays(3) + "\",\"endDate\":\""
                + ItineraryTestSupport.start().plusDays(4) + "\"}")).getStatus()).isEqualTo(200);

        assertThat(diningWithDaySpread(g.tripId())).isEqualTo(640000);
    }

    /** TASK-163 §6.2: tạo sau 21:00 ⇒ ngày 1 không có bữa nào; chọn phương án sau nửa đêm vẫn vậy. */
    @Test
    void task163_createdAfter21_firstDayHasNoMeal() throws Exception {
        Generated g = generated();
        jobRan(g.jobId(), firstDayAt("21:10"), firstDayAt("21:10"), firstDayAt("21:11"));
        selectedAt(g.tripId(), firstDayAt("21:15").plusHours(5));

        assertThat(diningWithDaySpread(g.tripId())).isEqualTo(480000);
    }

    /** TASK-163 TC-10: đọc 3 lịch một lần ⇒ một truy vấn {@code plan_job}, mỗi lịch theo lần tạo của mình. */
    @Test
    void task163_tc10_batchRead_onePlanJobQuery() throws Exception {
        Generated afternoon = generated();
        jobRan(afternoon.jobId(), firstDayAt("15:00"), firstDayAt("15:00"), firstDayAt("15:01"));
        Generated morning = generated();
        jobRan(morning.jobId(), firstDayAt("07:10"), firstDayAt("07:10"), firstDayAt("07:11"));
        Generated late = generated();
        jobRan(late.jobId(), firstDayAt("21:10"), firstDayAt("21:10"), firstDayAt("21:11"));
        List<Trip> all = new ArrayList<>();
        for (Generated g : List.of(afternoon, morning, late)) {
            selectedAt(g.tripId(), firstDayAt("21:30"));
            all.add(trips.get(USER_A, g.tripId()));
        }
        List<ItineraryView> views = new ArrayList<>();

        long reads = withDaySpread(() -> planJobReads(() -> views.addAll(
                sharedItineraries.readAll(all).views().values())));

        assertThat(reads).isEqualTo(1);
        assertThat(views.stream().collect(Collectors.toMap(v -> v.tripId().toString(), ItineraryQueryIT::diningOf)))
                .isEqualTo(Map.of(afternoon.tripId(), 640000L, morning.tripId(), 960000L,
                late.tripId(), 480000L));
    }

    /** TASK-163 AC-5: lần tạo lại xong sau lúc chọn ⇒ vẫn theo lần tạo cũ; chọn phương án mới ⇒ theo lần tạo mới. */
    @Test
    void task163_regenerated_followsNewRunOnlyAfterSelection() throws Exception {
        Generated g = generated();
        jobRan(g.jobId(), firstDayAt("15:00"), firstDayAt("15:00"), firstDayAt("15:01"));
        jobRan(insertJob(jdbc, g.tripId(), "succeeded"), firstDayAt("21:10"), firstDayAt("21:10"), firstDayAt("21:11"));

        selectedAt(g.tripId(), firstDayAt("15:05"));
        assertThat(diningWithDaySpread(g.tripId())).isEqualTo(640000);

        selectedAt(g.tripId(), firstDayAt("21:15"));
        assertThat(diningWithDaySpread(g.tripId())).isEqualTo(480000);
    }

    /** TASK-163 AC-5, AC-7: đọc theo lô, mỗi lịch so với lúc chọn của mình, không theo lúc chọn muộn nhất của lô. */
    @Test
    void task163_batchRead_eachItineraryUsesItsOwnSelectionTime() throws Exception {
        Generated early = generated();
        jobRan(early.jobId(), firstDayAt("15:00"), firstDayAt("15:00"), firstDayAt("15:01"));
        jobRan(insertJob(jdbc, early.tripId(), "succeeded"), firstDayAt("21:10"), firstDayAt("21:10"),
                firstDayAt("21:11"));
        selectedAt(early.tripId(), firstDayAt("15:05"));
        Generated late = generated();
        jobRan(late.jobId(), firstDayAt("21:20"), firstDayAt("21:20"), firstDayAt("21:21"));
        selectedAt(late.tripId(), firstDayAt("21:30"));
        List<Trip> both = List.of(trips.get(USER_A, early.tripId()), trips.get(USER_A, late.tripId()));

        Map<UUID, ItineraryView> views = withDaySpread(() -> sharedItineraries.readAll(both).views());

        assertThat(diningOf(views.get(UUID.fromString(early.tripId())))).isEqualTo(640000L);
        assertThat(diningOf(views.get(UUID.fromString(late.tripId())))).isEqualTo(480000L);
    }

    static Long diningOf(ItineraryView view) {
        return view.costEstimate().categories().stream().filter(c -> "dining".equals(c.category().value()))
                .findFirst().orElseThrow().amountVnd();
    }

    /** TASK-163 §6.2: bữa trưa không còn trong ngày 1 ⇒ không tính tiền, dòng quán vẫn trả về như đã lưu. */
    @Test
    void task163_mealOutsideFirstDay_rowStillReturned() throws Exception {
        Generated g = generated();
        jobRan(g.jobId(), firstDayAt("15:00"), firstDayAt("15:00"), firstDayAt("15:01"));
        selectedAt(g.tripId(), firstDayAt("15:05"));

        String on = withDaySpread(() -> send(getItinerary(g.tripId(), TOKEN_USER_A))).getContentAsString();

        assertThat(category(on, "dining").get("amountVnd")).isEqualTo(640000);
        assertThat((List<String>) JsonPath.read(on, "$.data.days[0].diningOptions[*].meal"))
                .containsExactly("lunch", "dinner");
    }

    /** TASK-163 AC-4, FR-4: tắt cờ, hoặc chọn trước ngày đi ⇒ không đọc {@code plan_job}. */
    @Test
    void task163_planJobReadOnlyWhenNeeded() throws Exception {
        Generated g = generated();
        jobRan(g.jobId(), firstDayAt("15:00"), firstDayAt("15:00"), firstDayAt("15:01"));
        selectedAt(g.tripId(), firstDayAt("15:05"));
        assertThat(planJobReads(() -> send(getItinerary(g.tripId(), TOKEN_USER_A)))).isZero();

        selectedAt(g.tripId(), firstDayAt("00:00").minusSeconds(1));
        assertThat(withDaySpread(() -> planJobReads(() -> send(getItinerary(g.tripId(), TOKEN_USER_A))))).isZero();
    }

    /** TASK-163 TC-11: xem trước chi phí khi không đổi gì ⇒ bằng chi phí của lịch. */
    @Test
    void task163_tc11_previewWithoutChange_equalsItineraryCost() throws Exception {
        Generated g = generated();
        jobRan(g.jobId(), firstDayAt("15:00"), firstDayAt("15:00"), firstDayAt("15:01"));
        selectedAt(g.tripId(), firstDayAt("15:05"));
        Trip trip = trips.get(USER_A, g.tripId());

        withDaySpread(() -> {
            ItineraryView view = itineraries.get(USER_A, g.tripId());
            CostEstimate preview = itineraries.previewCost(trip, view, new ItineraryService.Variant(
                    view.days().stream().collect(Collectors.toMap(ItineraryView.Day::date,
                            d -> d.activities().stream().map(a -> a.place().id()).toList())), Map.of(), Map.of()));
            assertThat(preview.categories()).isEqualTo(view.costEstimate().categories());
            assertThat(preview.totalVnd()).isEqualTo(view.costEstimate().totalVnd());
            return null;
        });
        assertThat(diningWithDaySpread(g.tripId())).isEqualTo(640000);
    }
}
