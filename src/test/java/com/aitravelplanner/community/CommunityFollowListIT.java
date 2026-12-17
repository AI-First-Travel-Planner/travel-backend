package com.aitravelplanner.community;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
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

import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityBlockIT.blockPath;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_MAIL_DOWN;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-051 · FR-BE-48 · {@code community-api.md} v0.1.2 §2.2 (followers, following). C = {@code mock:user-b} (hồ sơ
 * {@code public}), A = {@code mock:user-a} (chưa có hồ sơ, {@code private}), B = {@code mock:user-unverified},
 * D = {@code mock:mail-down}.
 */
@WebLayerTest
class CommunityFollowListIT {

    private static final UUID A = MockAccountSeeder.USER_A_ID;
    private static final UUID C = MockAccountSeeder.USER_B_ID;
    private static final UUID B = MockAccountSeeder.USER_UNVERIFIED_ID;
    private static final UUID D = MockAccountSeeder.MAIL_DOWN_ID;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @BeforeEach
    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM community_hidden_author");
        jdbc.update("DELETE FROM community_block");
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile");
        TestData.reset(jdbc);
        seeder.seed();
        jdbc.update("DELETE FROM community_follow");
    }

    // TC-01
    @Test
    void privateProfile_othersGet403_ownerGetsNewestFirst() throws Exception {
        follow(C, A, "2026-12-01T00:00:00Z");
        follow(D, A, "2026-12-02T00:00:00Z");

        mvc.perform(authed(get(followers(A)), TOKEN_USER_B))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_PRIVATE"))
                .andExpect(jsonPath("$.error.messageVi").value("Tài khoản này đang riêng tư."));
        mvc.perform(authed(get(following(A)), TOKEN_USER_B))
                .andExpect(status().isForbidden());

        mvc.perform(authed(get(followers(A)), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].accountId").value(D.toString()))
                .andExpect(jsonPath("$.data[1].accountId").value(C.toString()))
                .andExpect(jsonPath("$.data[1].username").value("mock_user_2"))
                .andExpect(jsonPath("$.data[1].isFollowing").value(false))
                .andExpect(jsonPath("$.pagination.total").value(2));
    }

    // TC-02
    @Test
    void blockedEitherWay_removedFromList() throws Exception {
        follow(A, C, "2026-12-01T00:00:00Z");
        follow(B, C, "2026-12-02T00:00:00Z");
        mvc.perform(authed(put(blockPath(D)), TOKEN_USER_A)).andExpect(status().isOk());

        mvc.perform(authed(get(followers(C)), TOKEN_MAIL_DOWN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].accountId").value(B.toString()))
                .andExpect(jsonPath("$.pagination.total").value(1));
        // Chiều ngược lại: người xem chặn người trong danh sách cũng bị bỏ.
        mvc.perform(authed(get(followers(C)), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.length()").value(2));
        mvc.perform(authed(put(blockPath(B)), TOKEN_USER_A)).andExpect(status().isOk());
        mvc.perform(authed(get(followers(C)), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].accountId").value(A.toString()));
    }

    // TC-03
    @Test
    void following_paginated_withIsFollowingOfViewer() throws Exception {
        follow(C, A, "2026-12-01T00:00:00Z");
        follow(C, B, "2026-12-02T00:00:00Z");
        follow(C, D, "2026-12-03T00:00:00Z");
        follow(A, D, "2026-12-04T00:00:00Z");

        mvc.perform(authed(get(following(C)).param("limit", "1"), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].accountId").value(D.toString()))
                .andExpect(jsonPath("$.data[0].isFollowing").value(true))
                .andExpect(jsonPath("$.pagination.limit").value(1))
                .andExpect(jsonPath("$.pagination.offset").value(0))
                .andExpect(jsonPath("$.pagination.total").value(3));
        mvc.perform(authed(get(following(C)).param("limit", "1").param("offset", "2"), TOKEN_USER_A))
                .andExpect(jsonPath("$.data[0].accountId").value(A.toString()));
    }

    // TC-04
    @Test
    void unknownOrBlockedByOwner_returns404_badPaging422() throws Exception {
        UUID nobody = UUID.fromString("01900000-0000-7000-8000-00000000dead");
        mvc.perform(authed(get(followers(nobody)), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));
        mvc.perform(authed(put(blockPath(A)), TOKEN_USER_B)).andExpect(status().isOk());
        mvc.perform(authed(get(following(C)), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));
        mvc.perform(authed(get(followers(C)).param("limit", "0"), TOKEN_MAIL_DOWN))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
    }

    @Test
    void callerBlockedOwner_returns404_followingPrivate403_ownerReads() throws Exception {
        follow(B, C, "2026-12-01T00:00:00Z");
        mvc.perform(authed(put(blockPath(C)), TOKEN_USER_A)).andExpect(status().isOk());
        mvc.perform(authed(get(followers(C)), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));

        follow(A, D, "2026-12-01T00:00:00Z");
        mvc.perform(authed(get(following(A)), TOKEN_MAIL_DOWN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_PRIVATE"));
        mvc.perform(authed(get(following(A)), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].accountId").value(D.toString()));
    }

    @Test
    void pagingBounds_422_andOffsetPastEnd_keepsTotal() throws Exception {
        follow(A, C, "2026-12-01T00:00:00Z");
        mvc.perform(authed(get(followers(C)).param("limit", "51"), TOKEN_MAIL_DOWN))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(authed(get(followers(C)).param("offset", "-1"), TOKEN_MAIL_DOWN))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(authed(get(followers(C)).param("offset", "5"), TOKEN_MAIL_DOWN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0))
                .andExpect(jsonPath("$.pagination.total").value(1));
    }

    private void follow(UUID follower, UUID followee, String at) {
        jdbc.update("INSERT INTO community_follow (follower_id, followee_id, created_at) VALUES (?, ?, ?::timestamptz)",
                follower, followee, at);
    }

    private static String followers(UUID id) {
        return ApiPaths.COMMUNITY_PROFILE_FOLLOWERS.replace("{accountId}", id.toString());
    }

    private static String following(UUID id) {
        return ApiPaths.COMMUNITY_PROFILE_FOLLOWING.replace("{accountId}", id.toString());
    }
}
