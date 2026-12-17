package com.aitravelplanner.community;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_UNVERIFIED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-047 · FR-BE-48 · {@code community-api.md} v0.1.2 §2.2 (follow). {@code mock:user-b} có hồ sơ {@code public}
 * và theo dõi {@code mock:user-a} (§5); {@code mock:user-a} chưa có hồ sơ ({@code private}).
 */
@WebLayerTest
class CommunityFollowIT {

    private static final String CONSENT_OK = "{\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}}";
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
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile");
        TestData.reset(jdbc);
        seeder.seed();
    }

    // TC-01
    @Test
    void followTwiceThenUnfollowTwice_countsOnce() throws Exception {
        mvc.perform(authed(put(followPath(USER_B)), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isFollowing").value(true))
                .andExpect(jsonPath("$.data.followerCount").value(1));
        mvc.perform(authed(put(followPath(USER_B)), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isFollowing").value(true))
                .andExpect(jsonPath("$.data.followerCount").value(1));
        mvc.perform(authed(delete(followPath(USER_B)), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isFollowing").value(false))
                .andExpect(jsonPath("$.data.followerCount").value(0));
        mvc.perform(authed(delete(followPath(USER_B)), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isFollowing").value(false))
                .andExpect(jsonPath("$.data.followerCount").value(0));
        assertThat(count("SELECT count(*) FROM community_follow WHERE followee_id = ?", USER_B)).isZero();
    }

    // TC-02
    @Test
    void followSelf_returns422_unknownAccount_returns404() throws Exception {
        mvc.perform(authed(put(followPath(USER_A)), TOKEN_USER_A))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_FOLLOW_SELF"))
                .andExpect(jsonPath("$.error.messageVi").value("Bạn không thể tự theo dõi mình."));
        mvc.perform(authed(delete(followPath(USER_A)), TOKEN_USER_A))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_FOLLOW_SELF"));

        UUID nobody = UUID.fromString("01900000-0000-7000-8000-00000000dead");
        mvc.perform(authed(put(followPath(nobody)), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"))
                .andExpect(jsonPath("$.error.messageVi").value("Không tìm thấy người dùng."));
        mvc.perform(authed(delete(followPath(nobody)), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));
    }

    // TC-03
    @Test
    void followPrivateProfile_hidesFollowerCount() throws Exception {
        mvc.perform(authed(put(followPath(USER_A)), TOKEN_USER_UNVERIFIED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isFollowing").value(true))
                .andExpect(jsonPath("$.data.followerCount").isEmpty());
        mvc.perform(authed(delete(followPath(USER_A)), TOKEN_USER_UNVERIFIED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.followerCount").isEmpty());
    }

    // TC-04
    @Test
    void myProfile_countsFollowersAndFollowing() throws Exception {
        mvc.perform(authed(put(followPath(USER_B)), TOKEN_USER_A)).andExpect(status().isOk());
        mvc.perform(authed(put(followPath(USER_B)), TOKEN_USER_UNVERIFIED)).andExpect(status().isOk());

        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_PROFILE), TOKEN_USER_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.followerCount").value(2))
                .andExpect(jsonPath("$.data.followingCount").value(1));

        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_PROFILE), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.followerCount").value(1))
                .andExpect(jsonPath("$.data.followingCount").value(1));
    }

    // TC-05
    @Test
    void deletingAccount_removesItsFollows_andLowersCounts() throws Exception {
        MockHttpServletResponse created = mvc.perform(authed(post(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(CONSENT_OK)).andReturn().getResponse();
        assertThat(created.getStatus()).isEqualTo(201);
        UUID newId = UUID.fromString(JsonPath.read(created.getContentAsString(), "$.data.id"));

        mvc.perform(authed(put(followPath(USER_B)), TOKEN_GOOGLE_NEW))
                .andExpect(jsonPath("$.data.followerCount").value(1));
        mvc.perform(authed(put(followPath(newId)), TOKEN_USER_B)).andExpect(status().isOk());

        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM community_follow WHERE follower_id = ? OR followee_id = ?",
                newId, newId)).isZero();
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_PROFILE), TOKEN_USER_B))
                .andExpect(jsonPath("$.data.followerCount").value(0))
                .andExpect(jsonPath("$.data.followingCount").value(1));
    }

    @Test
    void seeder_userBFollowsUserA_onlyWhenProfileFirstCreated() throws Exception {
        assertThat(count("SELECT count(*) FROM community_follow WHERE follower_id = ? AND followee_id = ?",
                USER_B, USER_A)).isEqualTo(1);
        mvc.perform(authed(delete(followPath(USER_A)), TOKEN_USER_B)).andExpect(status().isOk());

        seeder.seed();

        assertThat(count("SELECT count(*) FROM community_follow")).isZero();
    }

    @Test
    void myProfile_summaryCountsSeed() throws Exception {
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_PROFILE), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.followerCount").value(1))
                .andExpect(jsonPath("$.data.followingCount").value(0));
    }

    private static String followPath(UUID accountId) {
        return ApiPaths.COMMUNITY_PROFILE_FOLLOW.replace("{accountId}", accountId.toString());
    }

    private static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String token) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
