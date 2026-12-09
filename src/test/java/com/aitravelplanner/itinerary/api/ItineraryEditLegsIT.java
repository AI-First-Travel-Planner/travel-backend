package com.aitravelplanner.itinerary.api;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.itinerary.application.ItineraryLegRecalculator;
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
import java.util.Map;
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

/**
 * TASK-030 §10 TC-12 — chặng của ngày không bị sửa, chặng liên tỉnh giữ nguyên. TASK-033 §10 — ngày bị sửa được tính lại
 * chặng nội thành (thay FR-T030-10: trước đây chỉ bỏ, không tính lại).
 */
@WebLayerTest
class ItineraryEditLegsIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ItineraryLegRecalculator recalculator;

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

    UUID insertLeg(int dayIndex, String scope, UUID from, UUID to) {
        UUID id = UUID.randomUUID();
        UUID dayId = jdbc.queryForObject("SELECT id FROM itinerary_day WHERE day_index = ?", UUID.class, dayIndex);
        jdbc.update("""
                INSERT INTO itinerary_leg (id, day_id, scope, from_activity_id, to_activity_id, from_destination_id,
                    to_destination_id, transport_mode, duration_minutes, distance_meters, source, is_estimate,
                    route_status)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'motorbike', 12, 3000, 'OpenStreetMap (Valhalla)', true, 'available')""",
                id, dayId, scope, from, to, UUID.fromString(DA_NANG), UUID.fromString(DA_NANG));
        return id;
    }

    List<Map<String, Object>> intracity(String json, int day) {
        return JsonPath.read(json, "$.data.days[" + day + "].legs[?(@.scope == 'intracity')]");
    }

    UUID intracityId(int dayIndex) {
        return jdbc.queryForObject("""
                SELECT l.id FROM itinerary_leg l JOIN itinerary_day d ON d.id = l.day_id
                WHERE d.day_index = ? AND l.scope = 'intracity'""", UUID.class, dayIndex);
    }

    List<String> scopes(String json, int day) {
        return JsonPath.read(json, "$.data.days[" + day + "].legs[*].scope");
    }

    @Test
    void task033_tc01_tc02_putChangesDay1_recalculatesDay1Intracity_keepsIntercityAndDay2() throws Exception {
        Saved s = saved();
        UUID oldDay1 = intracityId(1);
        UUID oldDay2 = intracityId(2);
        String before = send(getItinerary(s.tripId(), TOKEN_USER_A)).getContentAsString();
        assertThat(scopes(before, 0)).containsExactlyInAnyOrder("intracity", "intercity");

        MockHttpServletResponse r = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(1,
                List.of(activity(s.a1().id(), P01, "09:00", "10:00"), activity(s.a2().id(), P02, "13:00", "14:00")),
                List.of(activity(s.b1().id(), P02, "09:00", "10:00"), activity(s.b2().id(), P04, "11:00", "12:00")))));

        assertThat(r.getStatus()).isEqualTo(200);
        String json = r.getContentAsString();
        assertThat(scopes(json, 0)).containsExactlyInAnyOrder("intracity", "intercity");
        Map<String, Object> leg = intracity(json, 0).get(0);
        assertThat(leg.get("id")).isNotEqualTo(oldDay1.toString());
        assertThat(leg).containsEntry("fromActivityId", s.a1().id().toString())
                .containsEntry("toActivityId", s.a2().id().toString())
                .containsEntry("fromDestinationId", DA_NANG).containsEntry("routeStatus", "available");
        assertThat((Integer) JsonPath.read(leg, "$.duration.minutes")).isNotNull();
        assertThat((Integer) JsonPath.read(leg, "$.distance.meters")).isPositive();
        assertThat((String) JsonPath.read(leg, "$.source.name")).isEqualTo("OpenStreetMap (Valhalla)");
        assertThat((String) JsonPath.read(leg, "$.cost.status")).isEqualTo("unknown");
        assertThat(scopes(json, 1)).containsExactly("intracity");
        assertThat(intracityId(2)).isEqualTo(oldDay2);
        String after = send(getItinerary(s.tripId(), TOKEN_USER_A)).getContentAsString();
        assertThat(intracity(after, 0)).hasSize(1);
        assertThat(intracity(after, 0).get(0).get("id")).isEqualTo(leg.get("id"));
        assertThat((Integer) JsonPath.read(after, "$.data.version")).isEqualTo(2);
    }

    @Test
    void task033_tc03_addActivityBetween_twoLegsInTimeOrder() throws Exception {
        Saved s = saved();

        MockHttpServletResponse r = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(1,
                List.of(activity(s.a1().id(), P01, "09:00", "10:00"), activity(null, P04, "10:15", "10:45"),
                        activity(s.a2().id(), P02, "11:00", "12:00")),
                List.of(activity(s.b1().id(), P02, "09:00", "10:00"), activity(s.b2().id(), P04, "11:00", "12:00")))));

        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        String json = r.getContentAsString();
        String added = JsonPath.read(json, "$.data.days[0].activities[?(@.place.id == '" + P04 + "')].id").toString()
                .replaceAll("[\\[\\]\"]", "");
        List<Map<String, Object>> legs = intracity(json, 0);
        assertThat(legs).extracting(l -> l.get("fromActivityId") + ">" + l.get("toActivityId"))
                .containsExactlyInAnyOrder(s.a1().id() + ">" + added, added + ">" + s.a2().id());
    }

    @Test
    void task033_tc04_deleteActivity_dayWithOneActivity_noIntracity() throws Exception {
        Saved s = saved();

        MockHttpServletResponse r = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(1,
                List.of(activity(s.a1().id(), P01, "09:00", "10:00")),
                List.of(activity(s.b1().id(), P02, "09:00", "10:00"), activity(s.b2().id(), P04, "11:00", "12:00")))));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(scopes(r.getContentAsString(), 0)).containsExactly("intercity");
        assertThat(intracityId(2)).isNotNull();
    }

    @Test
    void task033_tc06_afterEdit_mapHasDrawnSegment() throws Exception {
        Saved s = saved();
        send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(1,
                List.of(activity(s.a1().id(), P01, "09:00", "10:00"), activity(s.a2().id(), P02, "13:00", "14:00")),
                List.of(activity(s.b1().id(), P02, "09:00", "10:00"), activity(s.b2().id(), P04, "11:00", "12:00")))));

        String map = send(authed(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get(ApiPaths.ROUTING_TRIP_ITINERARY_MAP, s.tripId()), TOKEN_USER_A)).getContentAsString();

        assertThat((String) JsonPath.read(map, "$.data.days[0].segments[0].status")).isEqualTo("available");
        assertThat((String) JsonPath.read(map, "$.data.days[0].segments[0].encodedPolyline")).isNotBlank();
    }

    @Test
    void task033_tc08_staleVersion_doesNotWriteLegs() throws Exception {
        Saved s = saved();
        UUID day1 = jdbc.queryForObject("SELECT id FROM itinerary_day WHERE day_index = 1", UUID.class);
        UUID account = jdbc.queryForObject("SELECT account_id FROM trip WHERE id = ?", UUID.class,
                UUID.fromString(s.tripId()));
        jdbc.update("DELETE FROM itinerary_leg WHERE day_id = ? AND scope = 'intracity'", day1);

        boolean written = recalculator.recalculate(new AccountRef(account), s.tripId(), 99, java.util.Set.of(day1));

        assertThat(written).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM itinerary_leg WHERE day_id = ? AND scope = 'intracity'",
                Integer.class, day1)).isZero();
        assertThat(recalculator.recalculate(new AccountRef(account), s.tripId(), 1, java.util.Set.of(day1))).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM itinerary_leg WHERE day_id = ? AND scope = 'intracity'",
                Integer.class, day1)).isEqualTo(1);
    }

    @Test
    void tc12_task033_tc05_putOnlyPins_keepsLegs() throws Exception {
        Saved s = saved();
        UUID oldDay1 = intracityId(1);

        MockHttpServletResponse r = send(putActivities(s.tripId(), TOKEN_USER_A, activitiesBody(1,
                List.of(activity(s.a1().id(), P01, "09:00", "10:00", true), activity(s.a2().id(), P02, "11:00", "12:00")),
                List.of(activity(s.b1().id(), P02, "09:00", "10:00"), activity(s.b2().id(), P04, "11:00", "12:00")))));

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(scopes(r.getContentAsString(), 0)).containsExactlyInAnyOrder("intracity", "intercity");
        assertThat(intracityId(1)).isEqualTo(oldDay1);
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
