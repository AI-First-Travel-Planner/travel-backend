package com.aitravelplanner.collab;

import com.aitravelplanner.chat.ChatFixtures;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.CommunityHideIT;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import static com.aitravelplanner.chat.ChatFixtures.USER_B;
import static com.aitravelplanner.chat.ChatFixtures.read;
import static com.aitravelplanner.chat.ChatFixtures.together;
import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P01;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.P02;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activitiesBody;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.activity;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getItinerary;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.getTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.patchTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.putActivities;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-213 · FR-BE-69 · {@code collab-api.md} §1.2. A là Trưởng nhóm, B Người sửa, C Người xem. */
@WebLayerTest
class TripRoleIT {

    private static final String A = TOKEN_USER_A;
    private static final String B = TOKEN_USER_B;
    private static final String C = TOKEN_GOOGLE_NEW;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    MediaStorage storage;

    ChatFixtures people;
    CollabFixtures fx;
    UUID c;
    String trip;
    UUID job;
    UUID option;
    Act first;
    Act second;

    @BeforeEach
    void setUp() throws Exception {
        people = new ChatFixtures(mvc, jdbc, (MockMediaStorage) storage);
        people.reset(seeder);
        fx = new CollabFixtures(mvc, jdbc);
        c = CommunityHideIT.register(mvc, C);
        trip = createTrip(mvc, A);
        job = insertJob(jdbc, trip, "succeeded");
        first = Act.of(1, P01, "09:00", "10:00");
        second = Act.of(2, P02, "09:00", "10:00");
        option = insertOption(jdbc, job, 1, "valid", List.of(first, second));
        mvc.perform(select(trip, A, UUID.randomUUID().toString(), job, option)).andExpect(status().isCreated());
    }

    @AfterEach
    void tearDown() {
        people.reset(seeder);
    }

    // TC-01: người ngoài luôn nhận 404, không lộ chuyến có thật.
    @Test
    void everyPath_followsRoleTable() throws Exception {
        List<Function<String, MockHttpServletRequestBuilder>> view = List.of(
                t -> getTrip(trip, t),
                t -> getItinerary(trip, t),
                t -> authed(get(ApiPaths.PLANNER_PLAN_JOB_BY_ID, job), t),
                t -> authed(get(ApiPaths.TRIP_MEMBERS, trip), t));
        List<Function<String, MockHttpServletRequestBuilder>> edit = List.of(
                t -> putActivities(trip, t, body(1, "09:00")),
                t -> json(patch(ApiPaths.ITINERARY_TRIP_ACTIVITY, trip, first.id()), t, "{\"version\":2,\"isPinned\":true}"));
        List<Function<String, MockHttpServletRequestBuilder>> owner = List.of(
                t -> patchTrip(trip, t, "{\"version\":1,\"budgetVnd\":8000000}"),
                t -> authed(delete(ApiPaths.TRIP_TRIP_BY_ID, trip), t),
                t -> json(post(ApiPaths.PLANNER_TRIP_PLAN_JOBS, trip), t, "{}"),
                t -> select(trip, t, UUID.randomUUID().toString(), job, option),
                t -> authed(get(ApiPaths.COMMUNITY_TRIP_SHARE, trip), t),
                t -> json(put(ApiPaths.COMMUNITY_TRIP_SHARE, trip), t, "{\"level\":\"private\"}"),
                t -> json(post(ApiPaths.COMMUNITY_TRIP_SHARE_LINK_ROTATION, trip), t, "{}"));
        for (var r : concat(view, edit, owner)) {
            var response = mvc.perform(r.apply(B)).andReturn();
            assertThat(response.getResponse().getStatus()).as(response.getRequest().getMethod() + " "
                    + response.getRequest().getRequestURI()).isEqualTo(404);
        }

        fx.joined(A, trip, B, USER_B, "editor");
        fx.joined(A, trip, C, c, "viewer");
        for (var r : view) {
            for (String token : List.of(A, B, C)) {
                mvc.perform(r.apply(token)).andExpect(status().isOk());
            }
        }
        for (var r : edit) {
            error(mvc.perform(r.apply(C)), 403, "TRIP_NOT_EDITOR");
            mvc.perform(r.apply(B)).andExpect(status().isOk());
        }
        for (var r : owner) {
            error(mvc.perform(r.apply(B)), 403, "TRIP_NOT_OWNER");
            error(mvc.perform(r.apply(C)), 403, "TRIP_NOT_OWNER");
        }
    }

    // TC-02
    @Test
    void twoEditorsSavingTogether_oneConflicts() throws Exception {
        fx.joined(A, trip, B, USER_B, "editor");
        List<Integer> codes = together(List.of(
                () -> mvc.perform(putActivities(trip, A, body(1, "09:30"))).andReturn().getResponse().getStatus(),
                () -> mvc.perform(putActivities(trip, B, body(1, "09:15"))).andReturn().getResponse().getStatus()));
        assertThat(codes).containsExactlyInAnyOrder(200, 409);
    }

    // TC-03
    @Test
    void list_includesInvitedTrips() throws Exception {
        jdbc.update("DELETE FROM trip WHERE account_id = ?", USER_B); // chuyến mẫu
        String own = createTrip(mvc, B);
        fx.joined(A, trip, B, USER_B, "editor");
        fx.addNamed(A, trip, "Bé Na");
        list(B, "").andExpect(jsonPath("$.data[*].id", containsInAnyOrder(own, trip)))
                .andExpect(jsonPath("$.pagination.total").value(2))
                .andExpect(jsonPath("$.data[?(@.id=='" + trip + "')].myRole", contains("editor")))
                .andExpect(jsonPath("$.data[?(@.id=='" + trip + "')].memberCount", contains(3)))
                .andExpect(jsonPath("$.data[?(@.id=='" + own + "')].myRole", contains("owner")));
        list(B, "?limit=1&offset=1").andExpect(jsonPath("$.data", hasSize(1)));
        mvc.perform(getTrip(trip, B)).andExpect(jsonPath("$.data.myRole").value("editor"))
                .andExpect(jsonPath("$.data.memberCount").value(3));
        fx.leave(B, trip).andExpect(status().isOk());
        list(B, "").andExpect(jsonPath("$.data[*].id", contains(own)))
                .andExpect(jsonPath("$.pagination.total").value(1));
    }

    // TC-04
    @Test
    void storedResults_goneAfterLeaving() throws Exception {
        fx.joined(A, trip, B, USER_B, "editor");
        UUID member = fx.memberId(trip, USER_B);
        fx.transfer(A, trip, member).andExpect(status().isOk());
        String key = UUID.randomUUID().toString();
        named(B, key).andExpect(status().isCreated());
        named(B, key).andExpect(status().isCreated());
        fx.transfer(B, trip, fx.memberId(trip, ChatFixtures.USER_A)).andExpect(status().isOk());
        fx.leave(B, trip).andExpect(status().isOk());
        error(named(B, key), 404, "TRIP_NOT_FOUND");
    }

    private ResultActions named(String token, String key) throws Exception {
        return mvc.perform(authed(post(ApiPaths.TRIP_MEMBERS, trip), token).header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Bé Na\"}"));
    }

    private ResultActions list(String token, String query) throws Exception {
        return mvc.perform(authed(get(ApiPaths.TRIP_TRIPS + query), token)).andExpect(status().isOk());
    }

    private String body(int version, String start) {
        return activitiesBody(version, List.of(activity(first.id(), P01, start, "10:30")),
                List.of(activity(second.id(), P02, "09:00", "10:00")));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String token, String json) {
        return authed(b, token).header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(json);
    }

    @SafeVarargs
    private static <T> List<T> concat(List<T>... lists) {
        return java.util.Arrays.stream(lists).flatMap(List::stream).toList();
    }

    private static void error(ResultActions r, int http, String code) throws Exception {
        r.andExpect(status().is(http)).andExpect(jsonPath("$.error.code").value(code));
    }
}
