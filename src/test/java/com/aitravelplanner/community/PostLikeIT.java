package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityHideIT.register;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-059 · FR-BE-54, FR-BE-47 · {@code community-api.md} v0.1.2 §2.8 (like), §3.1, §3.4. C = google-new.
 * {@code …c0001}: {@code public} của A; {@code …c0002}: {@code link} của B; hồ sơ B {@code public} (§5).
 */
@WebLayerTest
class PostLikeIT {

    static final UUID USER_A = CommunityMockSeeder.MOCK_USER_A_ID;
    static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    static final UUID SHARED_1 = CommunityMockSeeder.SHARED_TRIP_1;
    static final UUID SHARED_2 = CommunityMockSeeder.SHARED_TRIP_2;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @BeforeEach
    void setUp() {
        reset();
    }

    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM community_post_like");
        jdbc.update("DELETE FROM community_comment_like");
        jdbc.update("DELETE FROM community_comment");
        jdbc.update("DELETE FROM community_hidden_post");
        jdbc.update("DELETE FROM community_report");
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
    void likeTwice_unlikeTwice() throws Exception {
        for (int i = 0; i < 2; i++) {
            like(SHARED_1, TOKEN_USER_B)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.isLiked").value(true))
                    .andExpect(jsonPath("$.data.likeCount").value(1));
        }
        assertThat(count("SELECT count(*) FROM community_post_like WHERE shared_trip_id = ?", SHARED_1)).isEqualTo(1);
        for (int i = 0; i < 2; i++) {
            unlike(SHARED_1, TOKEN_USER_B)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.isLiked").value(false))
                    .andExpect(jsonPath("$.data.likeCount").value(0));
        }
    }

    // TC-02
    @Test
    void linkPostNotOpened_orUnknown_orBlocked_404() throws Exception {
        like(SHARED_2, TOKEN_USER_A)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        unlike(SHARED_2, TOKEN_USER_A)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        like(UUID.randomUUID(), TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        mvc.perform(authed(put(ApiPaths.COMMUNITY_POST_LIKE.replace("{postId}", "not-a-uuid")), TOKEN_USER_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));

        mvc.perform(authed(put(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", USER_B.toString())), TOKEN_USER_A))
                .andExpect(status().isOk());
        like(SHARED_1, TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        assertThat(count("SELECT count(*) FROM community_post_like")).isZero();
    }

    // TC-03
    @Test
    void sharedTrip_likeCountAndIsLiked() throws Exception {
        register(mvc, TOKEN_GOOGLE_NEW);
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        like(SHARED_1, TOKEN_GOOGLE_NEW).andExpect(jsonPath("$.data.likeCount").value(2));

        sharedTrip(SHARED_1, TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.likeCount").value(2))
                .andExpect(jsonPath("$.data.isLiked").value(true));
        sharedTrip(SHARED_1, TOKEN_USER_A)
                .andExpect(jsonPath("$.data.likeCount").value(2))
                .andExpect(jsonPath("$.data.isLiked").value(false));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_FEED).param("tab", "for_you"), TOKEN_USER_B))
                .andExpect(jsonPath("$.data[?(@.sharedTrip.id == '" + SHARED_1 + "')].sharedTrip.likeCount").value(2))
                .andExpect(jsonPath("$.data[?(@.sharedTrip.id == '" + SHARED_1 + "')].sharedTrip.isLiked").value(true));
    }

    // TC-04
    @Test
    void deletingAccount_decreasesLikeCount() throws Exception {
        register(mvc, TOKEN_GOOGLE_NEW);
        like(SHARED_1, TOKEN_GOOGLE_NEW).andExpect(status().isOk());
        like(SHARED_1, TOKEN_USER_B).andExpect(jsonPath("$.data.likeCount").value(2));

        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());

        sharedTrip(SHARED_1, TOKEN_USER_B).andExpect(jsonPath("$.data.likeCount").value(1));
    }

    // TC-05
    @Test
    void profileLikeCount_sumOfPublicPosts() throws Exception {
        UUID userC = register(mvc, TOKEN_GOOGLE_NEW);
        UUID p1 = share(USER_B, "public");
        UUID p2 = share(USER_B, "public");
        likeRow(p1, USER_A);
        likeRow(p1, userC);
        likeRow(p2, USER_A);
        likeRow(SHARED_2, USER_A);

        profile(USER_B, TOKEN_USER_A)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.likeCount").value(3));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_PROFILE), TOKEN_USER_B))
                .andExpect(jsonPath("$.data.likeCount").value(3));
        // Hồ sơ private của A: người khác thấy null.
        likeRow(SHARED_1, USER_B);
        profile(USER_A, TOKEN_USER_B).andExpect(jsonPath("$.data.likeCount").isEmpty());
        profile(USER_A, TOKEN_USER_A).andExpect(jsonPath("$.data.likeCount").value(1));
    }

    private ResultActions like(UUID postId, String token) throws Exception {
        return mvc.perform(authed(put(ApiPaths.COMMUNITY_POST_LIKE.replace("{postId}", postId.toString())), token));
    }

    private ResultActions unlike(UUID postId, String token) throws Exception {
        return mvc.perform(authed(delete(ApiPaths.COMMUNITY_POST_LIKE.replace("{postId}", postId.toString())), token));
    }

    private ResultActions sharedTrip(UUID id, String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_SHARED_TRIP.replace("{sharedTripId}", id.toString())), token));
    }

    private ResultActions profile(UUID account, String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_PROFILE.replace("{accountId}", account.toString())), token));
    }

    /** Chia sẻ trên một chuyến không lịch trình (đủ cho số đếm hồ sơ). */
    private UUID share(UUID owner, String level) {
        UUID trip = UUID.randomUUID();
        jdbc.update("INSERT INTO trip (id, account_id, version, start_date, end_date, budget_vnd, traveler_count, "
                + "timezone, created_at, updated_at) VALUES (?, ?, 1, DATE '2027-04-01', DATE '2027-04-01', 3000000, "
                + "1, 'Asia/Ho_Chi_Minh', now(), now())", trip, owner);
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO community_shared_trip (id, trip_id, owner_id, level, link_token, show_dates, "
                        + "show_cost, caption, published_at, content_updated_at, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, true, true, NULL, now(), now(), now(), now())",
                id, trip, owner, level, "l" + id.toString().replace("-", ""));
        return id;
    }

    private void likeRow(UUID post, UUID account) {
        jdbc.update("INSERT INTO community_post_like (shared_trip_id, account_id, created_at) VALUES (?, ?, now())",
                post, account);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
