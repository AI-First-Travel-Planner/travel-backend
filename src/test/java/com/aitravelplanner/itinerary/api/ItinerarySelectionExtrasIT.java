package com.aitravelplanner.itinerary.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.DocumentContext;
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

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P04;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** TASK-190 §10, TC-04 đến TC-06. */
@WebLayerTest
class ItinerarySelectionExtrasIT {

    private static final String HOI_AN_PLACE = "01900000-0000-7000-8000-0000000e0301";
    private static final String FAIL = "tg_fail_new_activity";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        jdbc.execute("DROP TRIGGER IF EXISTS " + FAIL + " ON itinerary_activity");
        TestData.reset(jdbc);
    }

    // TC-04 — hoạt động ghim giữ id cũ trong phương án mới
    @Test
    void newOption_keepsExtrasOfPlacesStillThere() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        Act pinned = Act.of(1, P01, "09:00", "10:00");
        Act moved = Act.of(1, P02, "13:00", "14:00");
        Act gone = Act.of(2, P04, "09:00", "10:00");
        choose(tripId, List.of(pinned, moved, gone));
        ok(patchActivity(tripId, pinned, "{\"version\":1,\"isPinned\":true,\"note\":\"vé đã mua\",\"budgetVnd\":450000}"));
        ok(patchActivity(tripId, moved, "{\"version\":2,\"note\":\"mang áo\"}"));
        ok(patchActivity(tripId, gone, "{\"version\":3,\"note\":\"mất\"}"));

        DocumentContext chosen = choose(tripId, List.of(pinned, Act.of(2, P02, "15:00", "16:00")));

        for (DocumentContext json : List.of(chosen, ok(getItinerary(tripId, TOKEN_USER_A)))) {
            assertThat(json.read("$.data.version", Integer.class)).isEqualTo(5);
            assertThat(json.read("$.data.days[0].activities[0].note", String.class)).isEqualTo("vé đã mua");
            assertThat(json.read("$.data.days[0].activities[0].budgetVnd", Long.class)).isEqualTo(450_000);
            assertThat(json.read("$.data.days[1].activities[*].note", List.class)).isEqualTo(List.of("mang áo"));
        }
    }

    // TASK-191 TC-10
    @Test
    void newOption_keepsBackup_evenWhenBackupIsInAnotherDestination() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        Act a = Act.of(1, P01, "09:00", "10:00");
        Act b = Act.of(1, P02, "13:00", "14:00");
        choose(tripId, List.of(a, b));
        ok(patchActivity(tripId, a, "{\"version\":1,\"backupPlaceId\":\"" + P04 + "\"}"));
        jdbc.update("UPDATE itinerary_activity SET backup_place_id = ? WHERE id = ?", UUID.fromString(HOI_AN_PLACE),
                b.id());

        DocumentContext chosen = choose(tripId, List.of(a, b));

        assertThat(chosen.read("$.data.days[0].activities[*].backup.place.id", List.class))
                .isEqualTo(List.of(P04, HOI_AN_PLACE));
        // Đổi sang nơi ngoài các điểm đến thì cả lịch không mở được nữa nên bị từ chối
        MockHttpServletResponse swap = send(authed(post(ApiPaths.ITINERARY_TRIP_BACKUP_SWAP, tripId, b.id()),
                TOKEN_USER_A).contentType(MediaType.APPLICATION_JSON).content("{\"version\":3}"));
        assertThat(swap.getStatus()).isEqualTo(422);
        ok(getItinerary(tripId, TOKEN_USER_A));
    }

    // TC-05
    @Test
    void sameOptionAgain_changesNothing() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        Act a = Act.of(1, P01, "09:00", "10:00");
        UUID job = insertJob(jdbc, tripId, "succeeded");
        UUID option = insertOption(jdbc, job, 1, "valid", List.of(a));
        send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, option));
        ok(patchActivity(tripId, a, "{\"version\":1,\"note\":\"còn\"}"));

        DocumentContext again = ok(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, option));

        assertThat(again.read("$.data.version", Integer.class)).isEqualTo(2);
        assertThat(again.read("$.data.days[0].activities[0].note", String.class)).isEqualTo("còn");
    }

    // TC-06
    @Test
    void writeFails_oldItineraryAndExtrasStay() throws Exception {
        String tripId = createTrip(mvc, TOKEN_USER_A);
        Act a = Act.of(1, P01, "09:00", "10:00");
        choose(tripId, List.of(a));
        ok(patchActivity(tripId, a, "{\"version\":1,\"note\":\"còn\"}"));
        UUID job = insertJob(jdbc, tripId, "succeeded");
        UUID option = insertOption(jdbc, job, 1, "valid", List.of(Act.of(1, P01, "11:00", "12:00")));
        jdbc.execute("CREATE OR REPLACE FUNCTION fail_new_activity() RETURNS trigger AS $$ "
                + "BEGIN RAISE EXCEPTION 'simulated write failure'; END; $$ LANGUAGE plpgsql");
        jdbc.execute("CREATE TRIGGER " + FAIL + " BEFORE INSERT ON itinerary_activity "
                + "FOR EACH ROW EXECUTE FUNCTION fail_new_activity()");

        MockHttpServletResponse failed = send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, option));

        assertThat(failed.getStatus()).isEqualTo(500);
        DocumentContext after = ok(getItinerary(tripId, TOKEN_USER_A));
        assertThat(after.read("$.data.version", Integer.class)).isEqualTo(2);
        assertThat(after.read("$.data.days[0].activities[0].startTime", String.class)).isEqualTo("09:00");
        assertThat(after.read("$.data.days[0].activities[0].note", String.class)).isEqualTo("còn");
    }

    private DocumentContext choose(String tripId, List<Act> acts) throws Exception {
        UUID job = insertJob(jdbc, tripId, "succeeded");
        UUID option = insertOption(jdbc, job, 1, "valid", acts);
        MockHttpServletResponse r = send(select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job, option));
        assertThat(r.getStatus()).isEqualTo(201);
        return JsonPath.parse(r.getContentAsString(StandardCharsets.UTF_8));
    }

    private static MockHttpServletRequestBuilder patchActivity(String tripId, Act act, String json) {
        return authed(patch(ApiPaths.ITINERARY_TRIP_ACTIVITY, tripId, act.id()), TOKEN_USER_A)
                .contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }

    private DocumentContext ok(MockHttpServletRequestBuilder request) throws Exception {
        MockHttpServletResponse r = send(request);
        String body = r.getContentAsString(StandardCharsets.UTF_8);
        assertThat(r.getStatus()).as(body).isEqualTo(200);
        return JsonPath.parse(body);
    }
}
