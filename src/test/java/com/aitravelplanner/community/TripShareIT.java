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
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityHideIT.register;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-052 · FR-CD-48 · {@code community-api.md} v0.1.2 §2.5 (share, link-rotation), §3.3, §3.12, §3.13. */
@WebLayerTest
class TripShareIT {

    private static final String TOKEN_PATTERN = "^[A-Za-z0-9_-]{22}$";
    private static final String WEB_BASE = "http://localhost:8080";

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
    }

    // TC-01
    @Test
    void neverShared_isPrivateDefaults() throws Exception {
        UUID trip = tripWithItinerary(TOKEN_USER_A);
        String createdAt = jdbc.queryForObject("SELECT to_char(created_at AT TIME ZONE 'UTC', "
                + "'YYYY-MM-DD\"T\"HH24:MI:SS') FROM trip WHERE id = ?", String.class, trip);

        mvc.perform(authed(get(sharePath(trip)), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tripId").value(trip.toString()))
                .andExpect(jsonPath("$.data.sharedTripId").isEmpty())
                .andExpect(jsonPath("$.data.level").value("private"))
                .andExpect(jsonPath("$.data.linkToken").isEmpty())
                .andExpect(jsonPath("$.data.linkUrl").isEmpty())
                .andExpect(jsonPath("$.data.showDates").value(false))
                .andExpect(jsonPath("$.data.showCost").value(false))
                .andExpect(jsonPath("$.data.caption").isEmpty())
                .andExpect(jsonPath("$.data.publishedAt").isEmpty())
                .andExpect(jsonPath("$.data.updatedAt").value(org.hamcrest.Matchers.startsWith(createdAt)));
    }

    // TC-02
    @Test
    void toLink_issuesTokenAndUrl() throws Exception {
        UUID trip = tripWithItinerary(TOKEN_USER_A);
        MockHttpServletResponse r = share(trip, TOKEN_USER_A, "{\"level\":\"link\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.level").value("link"))
                .andExpect(jsonPath("$.data.sharedTripId").isNotEmpty())
                .andExpect(jsonPath("$.data.linkToken").value(org.hamcrest.Matchers.matchesPattern(TOKEN_PATTERN)))
                .andExpect(jsonPath("$.data.showDates").value(false))
                .andExpect(jsonPath("$.data.showCost").value(false))
                .andExpect(jsonPath("$.data.publishedAt").isEmpty())
                .andReturn().getResponse();
        String token = JsonPath.read(r.getContentAsString(), "$.data.linkToken");
        assertThat((String) JsonPath.read(r.getContentAsString(), "$.data.linkUrl")).isEqualTo(WEB_BASE + "/s/" + token);
        mvc.perform(authed(get(sharePath(trip)), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.linkToken").value(token));
    }

    // TC-03
    @Test
    void noItinerary_409_otherOwner_404_badBody_422() throws Exception {
        UUID bare = trip(TOKEN_USER_A);
        share(bare, TOKEN_USER_A, "{\"level\":\"public\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_TRIP_NOT_SHAREABLE"))
                .andExpect(jsonPath("$.error.messageVi").value("Chọn xong lịch trình rồi mới chia sẻ được."));
        share(bare, TOKEN_USER_A, "{\"level\":\"private\",\"caption\":\"ok\"}").andExpect(status().isOk());

        UUID mine = tripWithItinerary(TOKEN_USER_A);
        share(mine, TOKEN_USER_B, "{\"level\":\"link\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        mvc.perform(authed(get(sharePath(mine)), TOKEN_USER_B)).andExpect(status().isNotFound());

        share(mine, TOKEN_USER_A, "{\"level\":\"friends\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        share(mine, TOKEN_USER_A, "{}").andExpect(status().isUnprocessableEntity());
        share(mine, TOKEN_USER_A, "{\"level\":\"link\",\"caption\":\"" + "a".repeat(301) + "\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("caption"));
        share(mine, TOKEN_USER_A, "{\"level\":\"link\",\"showDates\":\"yes\"}").andExpect(status().isBadRequest());
        assertThat(count("SELECT count(*) FROM community_shared_trip WHERE trip_id = ?", mine)).isZero();
    }

    // TC-04
    @Test
    void levelTransitions_tokenAndPublishedAt() throws Exception {
        UUID trip = tripWithItinerary(TOKEN_USER_A);
        String t1 = token(share(trip, TOKEN_USER_A, "{\"level\":\"link\"}"));
        MockHttpServletResponse pub = share(trip, TOKEN_USER_A, "{\"level\":\"public\"}")
                .andExpect(jsonPath("$.data.publishedAt").isNotEmpty()).andReturn().getResponse();
        assertThat(tokenOf(pub)).isEqualTo(t1);
        String publishedAt = JsonPath.read(pub.getContentAsString(), "$.data.publishedAt");

        UUID shared = UUID.fromString(JsonPath.read(pub.getContentAsString(), "$.data.sharedTripId"));
        jdbc.update("INSERT INTO community_link_access (shared_trip_id, account_id, link_token, granted_at) "
                + "SELECT ?, id, ?, now() FROM account WHERE firebase_uid = 'mock-user-b'", shared, t1);

        share(trip, TOKEN_USER_A, "{\"level\":\"private\"}")
                .andExpect(jsonPath("$.data.linkToken").isEmpty())
                .andExpect(jsonPath("$.data.linkUrl").isEmpty())
                .andExpect(jsonPath("$.data.sharedTripId").value(shared.toString()));
        assertThat(count("SELECT count(*) FROM community_link_access")).isZero();

        String t4 = token(share(trip, TOKEN_USER_A, "{\"level\":\"link\"}")
                .andExpect(jsonPath("$.data.publishedAt").value(publishedAt)));
        assertThat(t4).isNotEqualTo(t1).matches(TOKEN_PATTERN);
    }

    // TC-05
    @Test
    void absentSwitches_keepPreviousValues_captionNullClears() throws Exception {
        UUID trip = tripWithItinerary(TOKEN_USER_A);
        share(trip, TOKEN_USER_A, "{\"level\":\"link\",\"showDates\":true,\"caption\":\"  Đà Lạt  \"}")
                .andExpect(jsonPath("$.data.caption").value("Đà Lạt"));
        share(trip, TOKEN_USER_A, "{\"level\":\"link\"}")
                .andExpect(jsonPath("$.data.showDates").value(true))
                .andExpect(jsonPath("$.data.showCost").value(false))
                .andExpect(jsonPath("$.data.caption").value("Đà Lạt"));
        share(trip, TOKEN_USER_A, "{\"level\":\"link\",\"caption\":null}")
                .andExpect(jsonPath("$.data.caption").isEmpty());
    }

    // TC-06
    @Test
    void identicalPut_changesNothing_realChangeBumpsBoth() throws Exception {
        UUID trip = tripWithItinerary(TOKEN_USER_A);
        String u1 = updatedAt(share(trip, TOKEN_USER_A, "{\"level\":\"public\",\"caption\":\"A\"}"));
        String c1 = contentUpdatedAt(trip);
        Thread.sleep(20);

        String u2 = updatedAt(share(trip, TOKEN_USER_A, "{\"level\":\"public\",\"caption\":\"A\"}"));
        assertThat(u2).isEqualTo(u1);
        assertThat(contentUpdatedAt(trip)).isEqualTo(c1);

        String u3 = updatedAt(share(trip, TOKEN_USER_A, "{\"level\":\"public\",\"caption\":\"B\"}"));
        assertThat(java.time.Instant.parse(u3)).isAfter(java.time.Instant.parse(u1));
        assertThat(contentUpdatedAt(trip)).isGreaterThan(c1);
    }

    // TC-07
    @Test
    void linkRotation_newToken_privateConflict_replaySameKey() throws Exception {
        UUID trip = tripWithItinerary(TOKEN_USER_A);
        rotate(trip, TOKEN_USER_A, UUID.randomUUID().toString())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_SHARE_PRIVATE"))
                .andExpect(jsonPath("$.error.messageVi").value("Chuyến đang ở chế độ riêng tư."));

        String t1 = token(share(trip, TOKEN_USER_A, "{\"level\":\"link\"}"));
        String c1 = contentUpdatedAt(trip);
        String key = UUID.randomUUID().toString();
        String t2 = token(rotate(trip, TOKEN_USER_A, key).andExpect(status().isOk()));
        assertThat(t2).isNotEqualTo(t1).matches(TOKEN_PATTERN);
        assertThat(contentUpdatedAt(trip)).isEqualTo(c1);

        assertThat(token(rotate(trip, TOKEN_USER_A, key).andExpect(status().isOk()))).isEqualTo(t2);
        mvc.perform(authed(get(sharePath(trip)), TOKEN_USER_A)).andExpect(jsonPath("$.data.linkToken").value(t2));

        share(trip, TOKEN_USER_A, "{\"level\":\"private\"}");
        rotate(trip, TOKEN_USER_A, UUID.randomUUID().toString()).andExpect(status().isConflict());
        rotate(trip, TOKEN_USER_B, UUID.randomUUID().toString()).andExpect(status().isNotFound());
    }

    // TC-08
    @Test
    void deletingOwnerAccount_removesShareAndAccess() throws Exception {
        UUID newId = register(mvc, TOKEN_GOOGLE_NEW);
        UUID trip = tripWithItinerary(TOKEN_GOOGLE_NEW);
        MockHttpServletResponse r = share(trip, TOKEN_GOOGLE_NEW, "{\"level\":\"public\"}").andReturn().getResponse();
        UUID shared = UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.sharedTripId"));
        jdbc.update("INSERT INTO community_link_access (shared_trip_id, account_id, link_token, granted_at) "
                + "SELECT ?, id, ?, now() FROM account WHERE firebase_uid = 'mock-user-b'", shared, tokenOf(r));

        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM community_shared_trip WHERE owner_id = ?", newId)).isZero();
        assertThat(count("SELECT count(*) FROM community_link_access WHERE shared_trip_id = ?", shared)).isZero();
    }

    // TC-09
    @Test
    void deletingTrip_removesShare() throws Exception {
        UUID trip = tripWithItinerary(TOKEN_USER_A);
        share(trip, TOKEN_USER_A, "{\"level\":\"link\"}").andExpect(status().isOk());

        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID.replace("{tripId}", trip.toString())), TOKEN_USER_A)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString()))
                .andExpect(status().is2xxSuccessful());

        assertThat(count("SELECT count(*) FROM community_shared_trip WHERE trip_id = ?", trip)).isZero();
    }

    private UUID trip(String token) throws Exception {
        LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
        MockHttpServletResponse r = mvc.perform(authed(post(ApiPaths.TRIP_TRIPS), token)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"destinationIds\":[\"01900000-0000-7000-8000-000000000002\"],\"startDate\":\"" + start
                        + "\",\"endDate\":\"" + start.plusDays(1) + "\",\"budgetVnd\":9000000}"))
                .andReturn().getResponse();
        assertThat(r.getStatus()).isEqualTo(201);
        return UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.id"));
    }

    private UUID tripWithItinerary(String token) throws Exception {
        UUID trip = trip(token);
        jdbc.update("INSERT INTO itinerary (id, trip_id, version, source_option_kind, source_option_id, timezone, "
                + "unscheduled_suggestions, lodging_options, selected_at, updated_at) "
                + "VALUES (?, ?, 1, 'valid', ?, 'Asia/Ho_Chi_Minh', '[]'::jsonb, '[]'::jsonb, now(), now())",
                UUID.randomUUID(), trip, UUID.randomUUID());
        return trip;
    }

    private ResultActions share(UUID trip, String token, String body) throws Exception {
        return mvc.perform(authed(put(sharePath(trip)), token).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions rotate(UUID trip, String token, String key) throws Exception {
        return mvc.perform(authed(post(ApiPaths.COMMUNITY_TRIP_SHARE_LINK_ROTATION
                .replace("{tripId}", trip.toString())), token).header(IdempotencyInterceptor.HEADER, key));
    }

    private static String sharePath(UUID trip) {
        return ApiPaths.COMMUNITY_TRIP_SHARE.replace("{tripId}", trip.toString());
    }

    private static String token(ResultActions r) throws Exception {
        return tokenOf(r.andReturn().getResponse());
    }

    private static String tokenOf(MockHttpServletResponse r) throws Exception {
        return JsonPath.read(r.getContentAsString(), "$.data.linkToken");
    }

    private static String updatedAt(ResultActions r) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.data.updatedAt");
    }

    private String contentUpdatedAt(UUID trip) {
        return jdbc.queryForObject("SELECT to_char(content_updated_at AT TIME ZONE 'UTC', "
                + "'YYYY-MM-DD HH24:MI:SS.US') FROM community_shared_trip WHERE trip_id = ?", String.class, trip);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
