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
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityBlockIT.blockPath;
import static com.aitravelplanner.community.CommunityBlockIT.followPath;
import static com.aitravelplanner.community.CommunityHideIT.hidePath;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_UNVERIFIED;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-050 · FR-BE-47 · {@code community-api.md} v0.1.2 §2.1 (profiles), §3.1. Dữ liệu §5: {@code mock:user-b} có hồ sơ
 * {@code public} ({@code mock_user_2}) và theo dõi {@code mock:user-a}; {@code mock:user-a} chưa có hồ sơ.
 */
@WebLayerTest
class CommunityProfileViewIT {

    private static final UUID USER_A = MockAccountSeeder.USER_A_ID;
    private static final UUID USER_B = MockAccountSeeder.USER_B_ID;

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
    }

    // TC-01
    @Test
    void privateProfileWithoutRow_hidesBioAndCounts() throws Exception {
        view(byId(USER_A), TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountId").value(USER_A.toString()))
                .andExpect(jsonPath("$.data.displayName").isEmpty())
                .andExpect(jsonPath("$.data.username").isEmpty())
                .andExpect(jsonPath("$.data.bio").isEmpty())
                .andExpect(jsonPath("$.data.profileVisibility").value("private"))
                .andExpect(jsonPath("$.data.followerCount").isEmpty())
                .andExpect(jsonPath("$.data.followingCount").isEmpty())
                .andExpect(jsonPath("$.data.likeCount").isEmpty())
                .andExpect(jsonPath("$.data.isMe").value(false))
                .andExpect(jsonPath("$.data.isFollowing").value(true))
                .andExpect(jsonPath("$.data.isFollowedBy").value(false))
                .andExpect(jsonPath("$.data.isBlocked").value(false))
                .andExpect(jsonPath("$.data.isAuthorHidden").value(false));
        // Phía người được theo dõi thấy "Đang theo dõi bạn".
        view(byId(USER_B), TOKEN_USER_A).andExpect(jsonPath("$.data.isFollowedBy").value(true));
    }

    @Test
    void privateProfileWithRow_keepsNames_hidesBio() throws Exception {
        jdbc.update("INSERT INTO community_profile (account_id, display_name, username, bio, profile_visibility, "
                + "created_at, updated_at) VALUES (?, 'An', 'an_a', 'Xin chào', 'private', now(), now())", USER_A);
        // Tên ở tài khoản từ TASK-067 (V33)
        jdbc.update("UPDATE account SET display_name = 'An' WHERE id = ?", USER_A);
        view(byUsername("an_a"), TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("An"))
                .andExpect(jsonPath("$.data.username").value("an_a"))
                .andExpect(jsonPath("$.data.bio").isEmpty())
                .andExpect(jsonPath("$.data.followerCount").isEmpty());
    }

    // TC-02
    @Test
    void publicProfileByUsername_caseInsensitive_hasCounts() throws Exception {
        view(byUsername("MOCK_USER_2"), TOKEN_USER_A)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountId").value(USER_B.toString()))
                .andExpect(jsonPath("$.data.username").value("mock_user_2"))
                .andExpect(jsonPath("$.data.displayName").value("Mock User 2"))
                .andExpect(jsonPath("$.data.profileVisibility").value("public"))
                .andExpect(jsonPath("$.data.followerCount").value(0))
                .andExpect(jsonPath("$.data.followingCount").value(1))
                .andExpect(jsonPath("$.data.likeCount").value(0))
                .andExpect(jsonPath("$.data.isMe").value(false))
                .andExpect(jsonPath("$.data.isFollowing").value(false))
                .andExpect(jsonPath("$.data.isFollowedBy").value(true));
    }

    // TC-03
    @Test
    void blockedByTarget_returns404_byIdAndUsername() throws Exception {
        mvc.perform(authed(put(blockPath(USER_A)), TOKEN_USER_B)).andExpect(status().isOk());
        view(byId(USER_B), TOKEN_USER_A)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));
        view(byUsername("mock_user_2"), TOKEN_USER_A)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));
    }

    // TC-04
    @Test
    void callerBlockedTarget_getsReducedProfile() throws Exception {
        mvc.perform(authed(put(blockPath(USER_B)), TOKEN_USER_A)).andExpect(status().isOk());
        view(byId(USER_B), TOKEN_USER_A)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountId").value(USER_B.toString()))
                .andExpect(jsonPath("$.data.displayName").value("Mock User 2"))
                .andExpect(jsonPath("$.data.username").value("mock_user_2"))
                .andExpect(jsonPath("$.data.isBlocked").value(true))
                .andExpect(jsonPath("$.data.bio").isEmpty())
                .andExpect(jsonPath("$.data.followerCount").isEmpty())
                .andExpect(jsonPath("$.data.followingCount").isEmpty())
                .andExpect(jsonPath("$.data.likeCount").isEmpty())
                .andExpect(jsonPath("$.data.isFollowing").value(false))
                .andExpect(jsonPath("$.data.isFollowedBy").value(false))
                .andExpect(jsonPath("$.data.isAuthorHidden").value(false));
    }

    // TC-05
    @Test
    void hiddenAuthor_flagged() throws Exception {
        mvc.perform(authed(put(hidePath(USER_B)), TOKEN_USER_A)).andExpect(status().isOk());
        view(byId(USER_B), TOKEN_USER_A).andExpect(jsonPath("$.data.isAuthorHidden").value(true));
    }

    // TC-06
    @Test
    void unknownIdOrUsername_returns404() throws Exception {
        view(byId(UUID.fromString("01900000-0000-7000-8000-00000000dead")), TOKEN_USER_A)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));
        view(byUsername("nobody_here"), TOKEN_USER_A).andExpect(status().isNotFound());
        view(byUsername("x"), TOKEN_USER_A)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));
    }

    @Test
    void self_sameAsMyProfile() throws Exception {
        view(byId(USER_B), TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isMe").value(true))
                .andExpect(jsonPath("$.data.followingCount").value(1))
                .andExpect(jsonPath("$.data.profileVisibility").value("public"));
        view(byId(USER_A), TOKEN_USER_A)
                .andExpect(jsonPath("$.data.isMe").value(true))
                .andExpect(jsonPath("$.data.followerCount").value(1))
                .andExpect(jsonPath("$.data.bio").isEmpty());
    }

    @Test
    void followingFlag_whenCallerFollows() throws Exception {
        mvc.perform(authed(put(followPath(USER_B)), TOKEN_USER_UNVERIFIED)).andExpect(status().isOk());
        view(byId(USER_B), TOKEN_USER_UNVERIFIED)
                .andExpect(jsonPath("$.data.isFollowing").value(true))
                .andExpect(jsonPath("$.data.isFollowedBy").value(false))
                .andExpect(jsonPath("$.data.followerCount").value(1));
    }

    private ResultActions view(String path, String token) throws Exception {
        return mvc.perform(authed(get(path), token));
    }

    private static String byId(UUID id) {
        return ApiPaths.COMMUNITY_PROFILE.replace("{accountId}", id.toString());
    }

    private static String byUsername(String username) {
        return ApiPaths.COMMUNITY_PROFILE_BY_USERNAME.replace("{username}", username);
    }
}
