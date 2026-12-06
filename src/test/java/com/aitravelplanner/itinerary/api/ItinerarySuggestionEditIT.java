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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P04;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activitiesBody;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activity;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.putActivities;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.suggestion;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-026 §10 TC-3 → TC-6 — đưa "gợi ý chưa xếp giờ" vào lịch qua {@code PUT …/itinerary/activities}. */
@WebLayerTest
class ItinerarySuggestionEditIT {

    static final String HOI_AN = "01900000-0000-7000-8000-000000000003";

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

    /**
     * Lịch trình version 1: ngày 1 A = P01 09:00–10:00; ngày 2 B = P01 14:00–15:00. Gợi ý: P04 {@code
     * visit_duration_unknown}, P02 {@code no_time_slot} ngày 1.
     */
    record Saved(String tripId, Act a, Act b) {
        String sameA() {
            return activity(a.id(), P01, "09:00", "10:00");
        }

        String sameB() {
            return activity(b.id(), P01, "14:00", "15:00");
        }
    }

    Saved saved() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        Act a = Act.of(1, P01, "09:00", "10:00");
        Act b = Act.of(2, P01, "14:00", "15:00");
        UUID opt = insertOption(jdbc, job, 1, "valid", List.of(a, b),
                List.of(suggestion(P04, "visit_duration_unknown", 0), suggestion(P02, "no_time_slot", 1)));
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, opt)).getStatus())
                .isEqualTo(201);
        return new Saved(tripId, a, b);
    }

    MockHttpServletResponse put(Saved s, int version, List<String> day1, List<String> day2) throws Exception {
        return send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(version, day1, day2)));
    }

    static List<String> suggestionPlaces(String json) {
        return JsonPath.read(json, "$.data.unscheduledSuggestions[*].place.id");
    }

    String itinerary(Saved s) throws Exception {
        MockHttpServletResponse r = send(getItinerary(s.tripId(), TOKEN_USER_A));
        assertThat(r.getStatus()).isEqualTo(200);
        return r.getContentAsString();
    }

    // TC-3 · AC-T026-1, AC-T026-2
    @Test
    void suggestionScheduled_becomesActivity_removedFromSuggestions() throws Exception {
        Saved s = saved();

        MockHttpServletResponse r = put(s, 1, List.of(s.sameA()),
                List.of(activity(null, P04, "09:00", "10:30"), s.sameB()));

        assertThat(r.getStatus()).isEqualTo(200);
        for (String json : List.of(r.getContentAsString(), itinerary(s))) {
            List<Map<String, Object>> day2 = JsonPath.read(json, "$.data.days[1].activities");
            assertThat(day2).hasSize(2);
            Map<String, Object> added = day2.get(0);
            assertThat(JsonPath.<String>read(added, "$.place.id")).isEqualTo(P04);
            assertThat(added.get("startTime")).isEqualTo("09:00");
            assertThat(added.get("endTime")).isEqualTo("10:30");
            assertThat(added.get("isManuallyEdited")).isEqualTo(true);
            assertThat(suggestionPlaces(json)).containsExactly(P02);
            assertThat((String) JsonPath.read(json, "$.data.unscheduledSuggestions[0].reason"))
                    .isEqualTo("no_time_slot");
        }
    }

    // TC-4 · AC-T026-1 — điểm đến của gợi ý đã bỏ khỏi chuyến đi
    @Test
    void suggestionOfDestinationNoLongerInTrip_stillAllowed_removed() throws Exception {
        Saved s = saved();
        jdbc.update("UPDATE trip_destination SET destination_id = ?::uuid WHERE trip_id = ?::uuid", HOI_AN,
                s.tripId());

        MockHttpServletResponse r = put(s, 1, List.of(s.sameA(), activity(null, P04, "11:00", "12:30")),
                List.of(s.sameB()));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(suggestionPlaces(r.getContentAsString())).containsExactly(P02);
    }

    // Review: gợi ý có địa điểm không còn đọc được (không thuộc điểm đến của ngày hay của chuyến đi) ⇒ 422, không 500
    @Test
    void suggestionPlaceUnreadable_placeNotAllowed() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        Act a = Act.of(1, P01, "09:00", "10:00");
        String hoiAnPlace = "01900000-0000-7000-8000-0000000e0301";
        UUID opt = insertOption(jdbc, job, 1, "valid", List.of(a),
                List.of(suggestion(hoiAnPlace, "visit_duration_unknown", 0)));
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, opt)).getStatus())
                .isEqualTo(201);

        MockHttpServletResponse r = send(putActivities(tripId, TOKEN_USER_A, activitiesBody(1,
                List.of(activity(a.id(), P01, "09:00", "10:00"), activity(null, hoiAnPlace, "11:00", "12:00")),
                List.of())));

        assertThat(r.getStatus()).isEqualTo(422);
        assertThat((List<String>) JsonPath.read(r.getContentAsString(), "$.error.details.fieldErrors[*].code"))
                .containsExactly("ITINERARY_PLACE_NOT_ALLOWED");
    }

    // TC-5 · AC-T026-3
    @Test
    void rejectedSave_suggestionsUnchanged() throws Exception {
        Saved s = saved();

        MockHttpServletResponse invalid = put(s, 1, List.of(activity(s.a().id(), P01, "11:00", "10:00")),
                List.of(activity(null, P04, "09:00", "10:30"), s.sameB()));
        MockHttpServletResponse stale = put(s, 0, List.of(s.sameA()),
                List.of(activity(null, P04, "09:00", "10:30"), s.sameB()));

        assertThat(invalid.getStatus()).isEqualTo(422);
        assertThat(stale.getStatus()).isEqualTo(409);
        assertThat(suggestionPlaces(itinerary(s))).containsExactly(P04, P02);
    }

    // TC-6 · AC-T026-4
    @Test
    void onlyExistingTimesChanged_suggestionsUnchanged() throws Exception {
        Saved s = saved();
        String before = itinerary(s);

        MockHttpServletResponse r = put(s, 1, List.of(activity(s.a().id(), P01, "10:00", "11:00")),
                List.of(s.sameB()));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat((Object) JsonPath.read(r.getContentAsString(), "$.data.unscheduledSuggestions"))
                .isEqualTo(JsonPath.read(before, "$.data.unscheduledSuggestions"));
    }
}
