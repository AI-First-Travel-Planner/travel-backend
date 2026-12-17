package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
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

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-053 · FR-CD-48 · {@code community-api.md} v0.1.2 §2.5 {@code GET /me/shares}. */
@WebLayerTest
class MySharesIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @BeforeEach
    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM community_link_access");
        jdbc.update("DELETE FROM community_shared_trip");
        jdbc.update("DELETE FROM community_block");
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile");
        TestData.reset(jdbc);
        seeder.seed();
        // Bỏ chuyến chia sẻ mẫu (TASK-054, contract §5): test tự dựng chuyến của mình
        jdbc.update("DELETE FROM community_shared_trip");
    }

    // TC-01
    @Test
    void onlyLinkAndPublic_newestUpdatedFirst() throws Exception {
        UUID priv = tripWithItinerary(TOKEN_USER_A);
        UUID link = tripWithItinerary(TOKEN_USER_A);
        UUID pub = tripWithItinerary(TOKEN_USER_A);
        UUID linkShare = share(link, TOKEN_USER_A, "link");
        Thread.sleep(20);
        UUID pubShare = share(pub, TOKEN_USER_A, "public");
        Thread.sleep(20);
        share(priv, TOKEN_USER_A, "link");
        Thread.sleep(20);
        share(priv, TOKEN_USER_A, "private");

        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_SHARES), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].tripId").value(pub.toString()))
                .andExpect(jsonPath("$.data[0].sharedTripId").value(pubShare.toString()))
                .andExpect(jsonPath("$.data[0].level").value("public"))
                .andExpect(jsonPath("$.data[1].tripId").value(link.toString()))
                .andExpect(jsonPath("$.data[1].sharedTripId").value(linkShare.toString()))
                .andExpect(jsonPath("$.data[1].level").value("link"))
                .andExpect(jsonPath("$.pagination.total").value(2))
                .andExpect(jsonPath("$.pagination.limit").value(20))
                .andExpect(jsonPath("$.pagination.offset").value(0));

        Thread.sleep(20);
        share(link, TOKEN_USER_A, "public");
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_SHARES).param("limit", "1").param("offset", "1"), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].tripId").value(pub.toString()))
                .andExpect(jsonPath("$.pagination.total").value(2));
    }

    // TC-02
    @Test
    void otherOwnersShares_notListed() throws Exception {
        share(tripWithItinerary(TOKEN_USER_B), TOKEN_USER_B, "public");
        UUID mine = tripWithItinerary(TOKEN_USER_A);
        share(mine, TOKEN_USER_A, "link");

        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_SHARES), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].tripId").value(mine.toString()))
                .andExpect(jsonPath("$.pagination.total").value(1));
    }

    // TC-03
    @Test
    void neverShared_empty_badPaging_422() throws Exception {
        tripWithItinerary(TOKEN_USER_A);
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_SHARES), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0))
                .andExpect(jsonPath("$.pagination.total").value(0));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_SHARES).param("limit", "0"), TOKEN_USER_A))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_SHARES).param("limit", "51"), TOKEN_USER_A))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_SHARES).param("offset", "-1"), TOKEN_USER_A))
                .andExpect(status().isUnprocessableEntity());
    }

    private UUID tripWithItinerary(String token) throws Exception {
        LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
        MockHttpServletResponse r = mvc.perform(authed(post(ApiPaths.TRIP_TRIPS), token)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"destinationIds\":[\"01900000-0000-7000-8000-000000000002\"],\"startDate\":\"" + start
                        + "\",\"endDate\":\"" + start.plusDays(1) + "\",\"budgetVnd\":9000000}"))
                .andReturn().getResponse();
        assertThat(r.getStatus()).isEqualTo(201);
        UUID trip = UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.id"));
        jdbc.update("INSERT INTO itinerary (id, trip_id, version, source_option_kind, source_option_id, timezone, "
                + "unscheduled_suggestions, lodging_options, selected_at, updated_at) "
                + "VALUES (?, ?, 1, 'valid', ?, 'Asia/Ho_Chi_Minh', '[]'::jsonb, '[]'::jsonb, now(), now())",
                UUID.randomUUID(), trip, UUID.randomUUID());
        return trip;
    }

    private UUID share(UUID trip, String token, String level) throws Exception {
        MockHttpServletResponse r = mvc.perform(authed(put(ApiPaths.COMMUNITY_TRIP_SHARE
                        .replace("{tripId}", trip.toString())), token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"level\":\"" + level + "\"}"))
                .andReturn().getResponse();
        assertThat(r.getStatus()).isEqualTo(200);
        return UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.sharedTripId"));
    }
}
