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
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-048 · FR-BE-49 · {@code community-api.md} v0.1.2 §2.2 ({@code COMMUNITY_BLOCKED}), §2.3 (blocks). */
@WebLayerTest
public class CommunityBlockIT {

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
        jdbc.update("DELETE FROM community_block");
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile");
        TestData.reset(jdbc);
        seeder.seed();
    }

    // TC-01
    @Test
    void block_removesFollowsBothWays_andListsBlocked() throws Exception {
        mvc.perform(authed(put(followPath(USER_B)), TOKEN_USER_A)).andExpect(status().isOk());
        assertThat(followsBetween(USER_A, USER_B)).isEqualTo(2);

        mvc.perform(authed(put(blockPath(USER_B)), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isBlocked").value(true));

        assertThat(followsBetween(USER_A, USER_B)).isZero();
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_BLOCKS), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].accountId").value(USER_B.toString()))
                .andExpect(jsonPath("$.data[0].username").value("mock_user_2"))
                .andExpect(jsonPath("$.data[0].isFollowing").value(false))
                .andExpect(jsonPath("$.pagination.total").value(1));
    }

    // TC-02
    @Test
    void afterBlock_blockerGets409_blockedGets404() throws Exception {
        mvc.perform(authed(put(blockPath(USER_B)), TOKEN_USER_A)).andExpect(status().isOk());

        mvc.perform(authed(put(followPath(USER_B)), TOKEN_USER_A))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_BLOCKED"))
                .andExpect(jsonPath("$.error.messageVi").value("Bạn đã chặn người này. Bỏ chặn để tiếp tục."));
        mvc.perform(authed(put(followPath(USER_A)), TOKEN_USER_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));
        assertThat(followsBetween(USER_A, USER_B)).isZero();
    }

    @Test
    void blockedUser_unfollowingBlocker_gets404_noCountLeak() throws Exception {
        mvc.perform(authed(put(blockPath(USER_A)), TOKEN_USER_B)).andExpect(status().isOk());

        mvc.perform(authed(delete(followPath(USER_B)), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));
    }

    // TC-03
    @Test
    void unblockTwice_returnsFalse_andDoesNotRefollow() throws Exception {
        mvc.perform(authed(put(blockPath(USER_B)), TOKEN_USER_A)).andExpect(status().isOk());

        for (int i = 0; i < 2; i++) {
            mvc.perform(authed(delete(blockPath(USER_B)), TOKEN_USER_A))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.isBlocked").value(false));
        }
        assertThat(followsBetween(USER_A, USER_B)).isZero();
        assertThat(count("SELECT count(*) FROM community_block")).isZero();
        mvc.perform(authed(put(followPath(USER_B)), TOKEN_USER_A)).andExpect(status().isOk());
    }

    // TC-04
    @Test
    void blockSelf_returns422_unknown_returns404() throws Exception {
        mvc.perform(authed(put(blockPath(USER_A)), TOKEN_USER_A))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_BLOCK_SELF"))
                .andExpect(jsonPath("$.error.messageVi").value("Bạn không thể tự chặn mình."));
        UUID nobody = UUID.fromString("01900000-0000-7000-8000-00000000dead");
        mvc.perform(authed(put(blockPath(nobody)), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));
    }

    @Test
    void blockingSomeoneWhoBlockedMe_isAllowed() throws Exception {
        mvc.perform(authed(put(blockPath(USER_A)), TOKEN_USER_B)).andExpect(status().isOk());
        mvc.perform(authed(put(blockPath(USER_B)), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isBlocked").value(true));
        mvc.perform(authed(put(blockPath(USER_B)), TOKEN_USER_A)).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM community_block")).isEqualTo(2);
    }

    // TC-06
    @Test
    void deletingBlockerAccount_removesItsBlocks() throws Exception {
        MockHttpServletResponse created = mvc.perform(authed(post(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(CONSENT_OK)).andReturn().getResponse();
        assertThat(created.getStatus()).isEqualTo(201);
        UUID newId = UUID.fromString(JsonPath.read(created.getContentAsString(), "$.data.id"));
        mvc.perform(authed(put(blockPath(USER_B)), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());

        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM community_block WHERE blocker_id = ? OR blocked_id = ?", newId, newId))
                .isZero();
        mvc.perform(authed(put(followPath(USER_A)), TOKEN_USER_B)).andExpect(status().isOk());
    }

    // TC-07
    @Test
    void blockList_newestFirst_paginated() throws Exception {
        for (UUID id : new UUID[] {MockAccountSeeder.USER_UNVERIFIED_ID, MockAccountSeeder.MAIL_DOWN_ID,
                MockAccountSeeder.PHONE_USER_ID}) {
            mvc.perform(authed(put(blockPath(id)), TOKEN_USER_A)).andExpect(status().isOk());
            Thread.sleep(5);
        }

        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_BLOCKS).param("limit", "2"), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].accountId").value(MockAccountSeeder.PHONE_USER_ID.toString()))
                .andExpect(jsonPath("$.data[1].accountId").value(MockAccountSeeder.MAIL_DOWN_ID.toString()))
                .andExpect(jsonPath("$.pagination.limit").value(2))
                .andExpect(jsonPath("$.pagination.offset").value(0))
                .andExpect(jsonPath("$.pagination.total").value(3));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_BLOCKS).param("limit", "2").param("offset", "2"), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].accountId").value(MockAccountSeeder.USER_UNVERIFIED_ID.toString()));
    }

    @Test
    void blockList_emptyAndBadPaging() throws Exception {
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_BLOCKS), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0))
                .andExpect(jsonPath("$.pagination.limit").value(20))
                .andExpect(jsonPath("$.pagination.total").value(0));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_BLOCKS).param("limit", "51"), TOKEN_USER_A))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_BLOCKS).param("offset", "-1"), TOKEN_USER_A))
                .andExpect(status().isUnprocessableEntity());
    }

    static String blockPath(UUID id) {
        return ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", id.toString());
    }

    static String followPath(UUID id) {
        return ApiPaths.COMMUNITY_PROFILE_FOLLOW.replace("{accountId}", id.toString());
    }

    public static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String token) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private int followsBetween(UUID a, UUID b) {
        return count("SELECT count(*) FROM community_follow WHERE (follower_id = ? AND followee_id = ?) "
                + "OR (follower_id = ? AND followee_id = ?)", a, b, b, a);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
