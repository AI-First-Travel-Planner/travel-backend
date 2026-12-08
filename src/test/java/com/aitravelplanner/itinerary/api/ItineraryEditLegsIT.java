package com.aitravelplanner.itinerary.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.DA_NANG;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P04;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activitiesBody;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activity;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.putActivities;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

/** TASK-030 §10 TC-12 — sửa tay bỏ chặng nội thành của ngày bị sửa (FR-T030-10). */
@WebLayerTest
class ItineraryEditLegsIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    record Saved(String tripId, Act a1, Act a2, Act b1, Act b2) {
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andReturn().getResponse();
    }

    /** Ngày 1: a1 → a2, ngày 2: b1 → b2; mỗi ngày một chặng nội thành, ngày 1 thêm một chặng liên tỉnh. */
    Saved saved() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        UUID job = insertJob(jdbc, tripId, "succeeded");
        Act a1 = Act.of(1, P01, "09:00", "10:00");
        Act a2 = Act.of(1, P02, "11:00", "12:00");
        Act b1 = Act.of(2, P02, "09:00", "10:00");
        Act b2 = Act.of(2, P04, "11:00", "12:00");
        UUID opt = insertOption(jdbc, job, 1, "valid", List.of(a1, a2, b1, b2));
        assertThat(send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, opt)).getStatus())
                .isEqualTo(201);
        insertLeg(1, "intracity", a1.id(), a2.id());
        insertLeg(1, "intercity", null, null);
        insertLeg(2, "intracity", b1.id(), b2.id());
        return new Saved(tripId, a1, a2, b1, b2);
    }

    void insertLeg(int dayIndex, String scope, UUID from, UUID to) {
        UUID dayId = jdbc.queryForObject("SELECT id FROM itinerary_day WHERE day_index = ?", UUID.class, dayIndex);
        jdbc.update("""
                INSERT INTO itinerary_leg (id, day_id, scope, from_activity_id, to_activity_id, from_destination_id,
                    to_destination_id, transport_mode, duration_minutes, distance_meters, source, is_estimate,
                    route_status)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'motorbike', 12, 3000, 'OpenStreetMap (Valhalla)', true, 'available')""",
                UUID.randomUUID(), dayId, scope, from, to, UUID.fromString(DA_NANG), UUID.fromString(DA_NANG));
    }

    List<String> scopes(String json, int day) {
        return JsonPath.read(json, "$.data.days[" + day + "].legs[*].scope");
    }

    @Test
    void tc12_putChangesDay1_dropsDay1Intracity_keepsIntercityAndDay2() throws Exception {
        Saved s = saved();
        String before = send(getItinerary(s.tripId(), TOKEN_USER_A)).getContentAsString();
        assertThat(scopes(before, 0)).containsExactlyInAnyOrder("intracity", "intercity");

        MockHttpServletResponse r = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(1,
                List.of(activity(s.a1().id(), P01, "09:00", "10:00"), activity(s.a2().id(), P02, "13:00", "14:00")),
                List.of(activity(s.b1().id(), P02, "09:00", "10:00"), activity(s.b2().id(), P04, "11:00", "12:00")))));

        assertThat(r.getStatus()).isEqualTo(200);
        String json = r.getContentAsString();
        assertThat(scopes(json, 0)).containsExactly("intercity");
        assertThat(scopes(json, 1)).containsExactly("intracity");
        String after = send(getItinerary(s.tripId(), TOKEN_USER_A)).getContentAsString();
        assertThat(scopes(after, 0)).containsExactly("intercity");
        assertThat(scopes(after, 1)).containsExactly("intracity");
    }

    @Test
    void tc12_putOnlyPins_keepsLegs() throws Exception {
        Saved s = saved();

        MockHttpServletResponse r = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(1,
                List.of(activity(s.a1().id(), P01, "09:00", "10:00", true), activity(s.a2().id(), P02, "11:00", "12:00")),
                List.of(activity(s.b1().id(), P02, "09:00", "10:00"), activity(s.b2().id(), P04, "11:00", "12:00")))));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(scopes(r.getContentAsString(), 0)).containsExactlyInAnyOrder("intracity", "intercity");
    }

    @Test
    void tc12_patchPin_keepsLegs() throws Exception {
        Saved s = saved();

        MockHttpServletResponse r = send(authed(patch(ApiPaths.ITINERARY_TRIP_ACTIVITY, s.tripId(), s.b1().id()),
                TOKEN_USER_A).contentType(MediaType.APPLICATION_JSON).content("{\"version\":1,\"isPinned\":true}"));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(scopes(r.getContentAsString(), 1)).containsExactly("intracity");
    }

    @Test
    void tc12_deleteActivityOnDay2_dropsDay2Intracity() throws Exception {
        Saved s = saved();

        MockHttpServletResponse r = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(1,
                List.of(activity(s.a1().id(), P01, "09:00", "10:00"), activity(s.a2().id(), P02, "11:00", "12:00")),
                List.of(activity(s.b1().id(), P02, "09:00", "10:00")))));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(scopes(r.getContentAsString(), 0)).containsExactlyInAnyOrder("intracity", "intercity");
        assertThat(scopes(r.getContentAsString(), 1)).isEmpty();
    }
}
