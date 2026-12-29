package com.aitravelplanner.itinerary.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.itinerary.application.ItineraryService;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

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

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ItineraryService itineraries;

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
                "isManuallyEdited", "warnings");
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
}
