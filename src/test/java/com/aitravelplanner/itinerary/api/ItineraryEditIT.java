package com.aitravelplanner.itinerary.api;

import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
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

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P04;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P07_LODGING;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P09_DINING;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.DA_NANG;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.start;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activitiesBody;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activity;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.putActivities;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-025 §10 TC-13 → TC-21 — {@code PUT /itinerary/trips/{tripId}/itinerary/activities}. */
@WebLayerTest
class ItineraryEditIT {

    /** Địa điểm mock Hội An — điểm đến không thuộc chuyến đi. */
    static final String HOI_AN_PLACE = "01900000-0000-7000-8000-0000000e0301";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andReturn().getResponse();
    }

    /** Lịch trình version 1: ngày 1 A = P01 09:00–10:00 (mở 08–17, vé 120.000); ngày 2 B = P02 09:00–10:00. */
    record Saved(String tripId, Act a, Act b) {
        String sameA() {
            return activity(a.id(), P01, "09:00", "10:00");
        }

        String sameB() {
            return activity(b.id(), P02, "09:00", "10:00");
        }
    }

    Saved saved() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        Act a = Act.of(1, P01, "09:00", "10:00");
        Act b = Act.of(2, P02, "09:00", "10:00");
        UUID opt = insertOption(jdbc, job, 1, "valid", List.of(a, b));
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, opt)).getStatus())
                .isEqualTo(201);
        return new Saved(tripId, a, b);
    }

    MockHttpServletResponse put(Saved s, int version, List<String> day1, List<String> day2) throws Exception {
        return send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(version, day1, day2)));
    }

    String itinerary(Saved s) throws Exception {
        MockHttpServletResponse r = send(getItinerary(s.tripId(), TOKEN_USER_A));
        assertThat(r.getStatus()).isEqualTo(200);
        return r.getContentAsString();
    }

    static Map<String, Object> activityOf(String json, Object id) {
        List<Map<String, Object>> found = JsonPath.read(json, "$.data.days[*].activities[?(@.id == '" + id + "')]");
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    static List<String> fieldCodes(String json) {
        return JsonPath.read(json, "$.error.details.fieldErrors[*].code");
    }

    // TC-13 · AC-T025-1
    @Test
    void changeTime_savedAndReturned_versionIncremented() throws Exception {
        Saved s = saved();

        MockHttpServletResponse r = put(s, 1, List.of(activity(s.a().id(), P01, "14:00", "15:00")),
                List.of(s.sameB()));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(r.getContentAsString(), "$.data.version")).isEqualTo(2);
        String json = itinerary(s);
        assertThat((Integer) JsonPath.read(json, "$.data.version")).isEqualTo(2);
        Map<String, Object> a = activityOf(json, s.a().id());
        assertThat(a.get("startTime")).isEqualTo("14:00");
        assertThat(a.get("endTime")).isEqualTo("15:00");
        assertThat(a.get("isManuallyEdited")).isEqualTo(true);
        assertThat(a.get("isPinned")).isEqualTo(false);
    }

    // TC-14 · AC-T025-2 — itinerary-api.md §2.8: hoạt động bắt đầu sau mang time_overlap trỏ hoạt động trước
    @Test
    void overlappingTimes_saved_withTimeOverlapWarning() throws Exception {
        Saved s = saved();

        MockHttpServletResponse r = put(s, 1, List.of(s.sameA(), activity(null, P04, "09:30", "10:30")),
                List.of(s.sameB()));

        assertThat(r.getStatus()).isEqualTo(200);
        String json = r.getContentAsString();
        List<Map<String, Object>> overlap = JsonPath.read(json,
                "$.data.days[0].activities[1].warnings[?(@.type == 'time_overlap')]");
        assertThat(overlap).hasSize(1);
        assertThat(overlap.get(0).get("relatedActivityId")).isEqualTo(s.a().id().toString());
        assertThat((String) JsonPath.read(json, "$.data.days[0].activities[1].place.id")).isEqualTo(P04);
    }

    // TC-15 · AC-T025-2
    @Test
    void outsideKnownOpeningHours_saved_withWarning() throws Exception {
        Saved s = saved();

        MockHttpServletResponse r = put(s, 1, List.of(activity(s.a().id(), P01, "18:00", "19:00")),
                List.of(s.sameB()));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(r.getContentAsString(),
                "$.data.days[0].activities[0].warnings[*].type")).containsExactly("outside_opening_hours");
    }

    // TC-16 · AC-T025-3
    @Test
    void startAfterEnd_422_nothingSaved() throws Exception {
        Saved s = saved();
        String before = itinerary(s);

        MockHttpServletResponse r = put(s, 1, List.of(activity(s.a().id(), P01, "11:00", "10:00")),
                List.of(activity(s.b().id(), P02, "13:00", "14:00")));

        assertThat(r.getStatus()).isEqualTo(422);
        String json = r.getContentAsString();
        assertThat((String) JsonPath.read(json, "$.error.code")).isEqualTo("ITINERARY_VALIDATION_FAILED");
        assertThat(fieldCodes(json)).containsExactly("ITINERARY_ACTIVITY_TIME_INVALID");
        assertThat((String) JsonPath.read(json, "$.error.details.fieldErrors[0].field"))
                .isEqualTo("days[0].activities[0].startTime");
        String after = itinerary(s);
        assertThat((Object) JsonPath.read(after, "$.data.days")).isEqualTo(JsonPath.read(before, "$.data.days"));
        assertThat((Integer) JsonPath.read(after, "$.data.version")).isEqualTo(1);
    }

    // TC-17 · AC-T025-4
    @Test
    void staleVersion_409_currentVersion_noOverwrite() throws Exception {
        Saved s = saved();

        MockHttpServletResponse stale = put(s, 0, List.of(s.sameA()), List.of(s.sameB()));
        MockHttpServletResponse first = put(s, 1, List.of(activity(s.a().id(), P01, "11:00", "12:00")),
                List.of(s.sameB()));
        MockHttpServletResponse second = put(s, 1, List.of(activity(s.a().id(), P01, "13:00", "14:00")),
                List.of(s.sameB()));

        assertThat(stale.getStatus()).isEqualTo(409);
        assertThat((String) JsonPath.read(stale.getContentAsString(), "$.error.code"))
                .isEqualTo("ITINERARY_VERSION_CONFLICT");
        assertThat((Integer) JsonPath.read(stale.getContentAsString(), "$.error.details.currentVersion"))
                .isEqualTo(1);
        assertThat(first.getStatus()).isEqualTo(200);
        assertThat(second.getStatus()).isEqualTo(409);
        assertThat((Integer) JsonPath.read(second.getContentAsString(), "$.error.details.currentVersion"))
                .isEqualTo(2);
        assertThat(activityOf(itinerary(s), s.a().id()).get("startTime")).isEqualTo("11:00");
    }

    // TC-18 · AC-T025-5
    @Test
    void editOne_everythingElseUnchanged() throws Exception {
        Saved s = saved();
        String before = itinerary(s);

        MockHttpServletResponse r = put(s, 1, List.of(activity(s.a().id(), P01, "11:00", "12:00")),
                List.of(s.sameB()));

        assertThat(r.getStatus()).isEqualTo(200);
        String after = itinerary(s);
        assertThat((Object) JsonPath.read(after, "$.data.days[1]")).isEqualTo(JsonPath.read(before, "$.data.days[1]"));
        for (String path : List.of("$.data.days[0].date", "$.data.days[0].dayIndex", "$.data.days[0].destinationId",
                "$.data.days[0].legs", "$.data.days[0].diningOptions", "$.data.unscheduledSuggestions",
                "$.data.lodgingOptions", "$.data.sourceOptionKind", "$.data.selectedAt", "$.data.mismatch")) {
            assertThat((Object) JsonPath.read(after, path)).as(path).isEqualTo(JsonPath.read(before, path));
        }
        assertThat(activityOf(after, s.b().id()).get("isManuallyEdited")).isEqualTo(false);
    }

    // TC-19 · AC-T025-7, AC-T025-9
    @Test
    void addFromTripDestination_created_costRecalculated_otherDestinationRejected() throws Exception {
        Saved s = saved();
        int ticketsBefore = tickets(itinerary(s));

        MockHttpServletResponse added = put(s, 1, List.of(s.sameA(), activity(null, P01, "14:00", "15:00")),
                List.of(s.sameB()));
        MockHttpServletResponse rejected = put(s, 2, List.of(s.sameA(), activity(null, HOI_AN_PLACE, "16:00",
                "17:00")), List.of(s.sameB()));

        assertThat(added.getStatus()).isEqualTo(200);
        String json = added.getContentAsString();
        List<Map<String, Object>> day1 = JsonPath.read(json, "$.data.days[0].activities");
        assertThat(day1).hasSize(2);
        Map<String, Object> created = day1.get(1);
        assertThat(created.get("id")).isNotNull().isNotEqualTo(s.a().id().toString());
        assertThat(created.get("isManuallyEdited")).isEqualTo(true);
        assertThat(created.get("isPinned")).isEqualTo(false);
        assertThat(tickets(json)).isEqualTo(ticketsBefore + 240000);
        assertThat(rejected.getStatus()).isEqualTo(422);
        assertThat(fieldCodes(rejected.getContentAsString())).containsExactly("ITINERARY_PLACE_NOT_ALLOWED");
    }

    static int tickets(String json) {
        List<Integer> amounts = JsonPath.read(json,
                "$.data.costEstimate.categories[?(@.category == 'attraction_tickets')].amountVnd");
        assertThat(amounts).hasSize(1);
        return amounts.get(0);
    }

    // AC-T025-8 qua HTTP: isPinned được đọc từ body, không tính là sửa tay; vắng ⇒ giữ
    @Test
    void isPinnedInBody_pinsWithoutManualEdit_absentKeepsPin() throws Exception {
        Saved s = saved();

        MockHttpServletResponse pinned = put(s, 1, List.of(s.sameA()),
                List.of(activity(s.b().id(), P02, "09:00", "10:00", true)));
        MockHttpServletResponse kept = put(s, 2, List.of(s.sameA()),
                List.of(activity(s.b().id(), P02, "11:00", "12:00")));

        assertThat(pinned.getStatus()).isEqualTo(200);
        Map<String, Object> b = activityOf(pinned.getContentAsString(), s.b().id());
        assertThat(b.get("isPinned")).isEqualTo(true);
        assertThat(b.get("isManuallyEdited")).isEqualTo(false);
        assertThat(kept.getStatus()).isEqualTo(200);
        Map<String, Object> after = activityOf(kept.getContentAsString(), s.b().id());
        assertThat(after.get("isPinned")).isEqualTo(true);
        assertThat(after.get("isManuallyEdited")).isEqualTo(true);
    }

    // TC-20 · AC-T025-10
    @Test
    void activityLeftOut_deleted() throws Exception {
        Saved s = saved();

        MockHttpServletResponse r = put(s, 1, List.of(s.sameA()), List.of());

        assertThat(r.getStatus()).isEqualTo(200);
        String json = itinerary(s);
        List<Object> ids = JsonPath.read(json, "$.data.days[*].activities[*].id");
        assertThat(ids).containsExactly(s.a().id().toString());
    }

    // TC-21
    @Test
    void notFoundAndMissingVersion() throws Exception {
        Saved s = saved();
        String body = activitiesBody(1, List.of(s.sameA()), List.of(s.sameB()));
        String noItinerary = createTrip(mvc, TOKEN_USER_A);

        MockHttpServletResponse other = send(putActivities(s.tripId(), TOKEN_USER_B, body));
        MockHttpServletResponse none = send(putActivities(noItinerary, TOKEN_USER_A, body));
        MockHttpServletResponse noVersion = send(putActivities(s.tripId(), TOKEN_USER_A,
                body.replace("\"version\":1,", "")));

        assertThat(other.getStatus()).isEqualTo(404);
        assertThat((String) JsonPath.read(other.getContentAsString(), "$.error.code")).isEqualTo("TRIP_NOT_FOUND");
        assertThat(none.getStatus()).isEqualTo(404);
        assertThat((String) JsonPath.read(none.getContentAsString(), "$.error.code")).isEqualTo("ITINERARY_NOT_FOUND");
        assertThat(noVersion.getStatus()).isEqualTo(422);
        assertThat((String) JsonPath.read(noVersion.getContentAsString(), "$.error.code"))
                .isEqualTo("COMMON_VALIDATION_FAILED");
    }

    static final String LODGING_8 = "01900000-0000-7000-8000-0000000e0208";
    static final String DINING_10 = "01900000-0000-7000-8000-0000000e0210";
    static final String DINING_HOI_AN = "01900000-0000-7000-8000-0000000e0309";

    static String meal(String meal, String selected, String alternatives) {
        return "{\"meal\":\"" + meal + "\",\"selectedPlaceIds\":[" + quoted(selected)
                + "],\"alternativePlaceIds\":[" + quoted(alternatives) + "]}";
    }

    /** {@code "a,b"} ⇒ {@code "a","b"}; rỗng ⇒ rỗng. */
    static String quoted(String ids) {
        return ids.isEmpty() ? "" : "\"" + String.join("\",\"", ids.split(",")) + "\"";
    }

    /** Lịch 2 ngày, ngày 1 có P01 09:00–10:00, mỗi ngày quán 0209 lưu như dòng cũ (⇒ trưa), chỗ ở 0208. */
    record WithChoices(String tripId, String act) {
    }

    WithChoices savedWithChoices() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        Act a = Act.of(1, P01, "09:00", "10:00");
        UUID opt = insertOption(jdbc, job, 1, "valid", List.of(a), List.of(), LODGING_8, P09_DINING);
        send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, opt));
        return new WithChoices(tripId, activity(a.id(), P01, "09:00", "10:00"));
    }

    /** TASK-078, TASK-081 TC-03: đổi quán theo bữa và nơi ở trong cùng lần lưu; không gửi thì giữ; nơi sai ⇒ 422. */
    @Test
    void task081_tc03_mealsAndLodging_savedKeptAndRejected() throws Exception {
        WithChoices s = savedWithChoices();

        String ok = send(putActivities(s.tripId(), TOKEN_USER_A, choices(1, s.act(),
                meal("lunch", DINING_10, P09_DINING), "\"" + P07_LODGING + "\""))).getContentAsString(StandardCharsets.UTF_8);
        assertThat(JsonPath.<Integer>read(ok, "$.data.version")).isEqualTo(2);
        assertThat(JsonPath.<List<String>>read(ok, "$.data.days[0].diningOptions[*].place.id"))
                .containsExactly(DINING_10, P09_DINING);
        assertThat(JsonPath.<List<String>>read(ok, "$.data.days[0].diningOptions[*].meal"))
                .containsExactly("lunch", "lunch");
        assertThat(JsonPath.<List<Boolean>>read(ok, "$.data.days[0].diningOptions[*].isSelected"))
                .containsExactly(true, false);
        assertThat(JsonPath.<List<Integer>>read(ok, "$.data.days[0].diningOptions[*].rank")).containsExactly(1, 2);
        assertThat(JsonPath.<List<Boolean>>read(ok, "$.data.days[0].diningOptions[*].isUsedForCost"))
                .containsExactly(true, false);
        assertThat(JsonPath.<List<String>>read(ok, "$.data.days[1].diningOptions[*].place.id"))
                .containsExactly(P09_DINING);
        assertThat(JsonPath.<List<String>>read(ok, "$.data.lodgingOptions[0].choices[*].place.id"))
                .containsExactly(P07_LODGING);
        assertThat(JsonPath.<Boolean>read(ok, "$.data.lodgingOptions[0].choices[0].isUsedForCost")).isTrue();

        for (String meals : List.of(meal("lunch", P01, ""), meal("lunch", DINING_HOI_AN, ""),
                meal("lunch", DINING_10 + "," + P09_DINING, ""), meal("lunch", P09_DINING, "") + "," + meal("dinner", P09_DINING, ""),
                meal("cafe", DINING_10, P09_DINING + "," + P09_DINING))) {
            MockHttpServletResponse bad = send(putActivities(s.tripId(), TOKEN_USER_A,
                    choices(2, s.act(), meals, "\"" + LODGING_8 + "\"")));
            assertThat(bad.getStatus()).as(meals).isEqualTo(422);
            assertThat(JsonPath.<List<String>>read(bad.getContentAsString(StandardCharsets.UTF_8),
                    "$.error.details.fieldErrors[*].code")).containsExactly("ITINERARY_PLACE_NOT_ALLOWED");
        }
        assertThat(send(putActivities(s.tripId(), TOKEN_USER_A, choices(2, s.act(), "", "\"" + P09_DINING + "\"")))
                .getStatus()).isEqualTo(422);

        String kept = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(2, List.of(s.act()), List.of())))
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(JsonPath.<List<String>>read(kept, "$.data.days[0].diningOptions[*].place.id"))
                .containsExactly(DINING_10, P09_DINING);
        assertThat(JsonPath.<List<String>>read(kept, "$.data.lodgingOptions[0].choices[*].place.id"))
                .containsExactly(P07_LODGING);
    }

    /** AC: chỉ gửi bữa tối ⇒ đổi quán tối, giữ quán trưa; gửi bữa với hai danh sách rỗng ⇒ xoá quán của bữa đó. */
    @Test
    void task081_tc03_oneMealOnly_othersKept_emptyListsClear() throws Exception {
        WithChoices s = savedWithChoices();

        String dinner = send(putActivities(s.tripId(), TOKEN_USER_A, choices(1, s.act(), meal("dinner", DINING_10, ""),
                ""))).getContentAsString(StandardCharsets.UTF_8);
        assertThat(JsonPath.<List<String>>read(dinner, "$.data.days[0].diningOptions[*].meal"))
                .containsExactly("lunch", "dinner");
        assertThat(JsonPath.<List<String>>read(dinner, "$.data.days[0].diningOptions[*].place.id"))
                .containsExactly(P09_DINING, DINING_10);
        assertThat(JsonPath.<List<Boolean>>read(dinner, "$.data.days[0].diningOptions[*].isUsedForCost"))
                .containsExactly(true, true);

        String cleared = send(putActivities(s.tripId(), TOKEN_USER_A, choices(2, s.act(), meal("dinner", "", ""),
                ""))).getContentAsString(StandardCharsets.UTF_8);
        assertThat(JsonPath.<List<String>>read(cleared, "$.data.days[0].diningOptions[*].place.id"))
                .containsExactly(P09_DINING);
        assertThat(JsonPath.<Object>read(cleared, "$.data.costEstimate.totalVnd"))
                .isEqualTo(JsonPath.read(send(getItinerary(s.tripId(), TOKEN_USER_A))
                        .getContentAsString(StandardCharsets.UTF_8), "$.data.costEstimate.totalVnd"));
    }

    /** TC-09, FR-T081-1: body còn {@code diningPlaceIds} hoặc một bữa gửi hai lần ⇒ 422 COMMON_VALIDATION_FAILED. */
    @Test
    void task081_tc09_diningPlaceIdsOrMealTwice_422_nothingSaved() throws Exception {
        WithChoices s = savedWithChoices();
        String legacy = "{\"version\":1,\"days\":[{\"date\":\"" + start() + "\",\"activities\":[" + s.act()
                + "],\"diningPlaceIds\":[\"" + DINING_10 + "\"]},{\"date\":\"" + start().plusDays(1)
                + "\",\"activities\":[]}]}";

        MockHttpServletResponse bad = send(putActivities(s.tripId(), TOKEN_USER_A, legacy));
        String body = bad.getContentAsString(StandardCharsets.UTF_8);
        assertThat(bad.getStatus()).isEqualTo(422);
        assertThat(JsonPath.<String>read(body, "$.error.code")).isEqualTo("COMMON_VALIDATION_FAILED");
        assertThat(JsonPath.<List<String>>read(body, "$.error.details.fieldErrors[*].field"))
                .containsExactly("days[0].diningPlaceIds");

        MockHttpServletResponse twice = send(putActivities(s.tripId(), TOKEN_USER_A, choices(1, s.act(),
                meal("dinner", DINING_10, "") + "," + meal("dinner", "", ""), "")));
        assertThat(twice.getStatus()).isEqualTo(422);
        assertThat(JsonPath.<List<String>>read(twice.getContentAsString(StandardCharsets.UTF_8),
                "$.error.details.fieldErrors[*].field")).containsExactly("days[0].meals");
        assertThat(send(putActivities(s.tripId(), TOKEN_USER_A, choices(1, s.act(), meal("breakfast", "", ""), "")))
                .getStatus()).isEqualTo(422);

        String now = send(getItinerary(s.tripId(), TOKEN_USER_A)).getContentAsString(StandardCharsets.UTF_8);
        assertThat(JsonPath.<Integer>read(now, "$.data.version")).isEqualTo(1);
        assertThat(JsonPath.<List<String>>read(now, "$.data.days[0].diningOptions[*].place.id"))
                .containsExactly(P09_DINING);
    }

    /** {@code meals} rỗng ⇒ không gửi field; {@code lodging} rỗng ⇒ không gửi {@code lodgingOptions}. */
    private static String choices(int version, String activity, String meals, String lodging) {
        return "{\"version\":" + version + ",\"days\":[{\"date\":\"" + start() + "\",\"activities\":[" + activity
                + "]" + (meals.isEmpty() ? "" : ",\"meals\":[" + meals + "]") + "},{\"date\":\"" + start().plusDays(1)
                + "\",\"activities\":[]}]" + (lodging.isEmpty() ? "" : ",\"lodgingOptions\":[{\"destinationId\":\""
                + DA_NANG + "\",\"placeIds\":[" + lodging + "]}]") + "}";
    }
}
