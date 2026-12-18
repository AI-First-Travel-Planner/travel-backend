package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.community.application.CommunityAccess;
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
import static com.aitravelplanner.community.CommunityHideIT.register;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-055 · FR-BE-53 · {@code community-api.md} v0.1.2 §2.3 (hidden-posts), §4. */
@WebLayerTest
class HiddenPostIT {

    static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    static final UUID SHARED_1 = CommunityMockSeeder.SHARED_TRIP_1;
    static final UUID SHARED_2 = CommunityMockSeeder.SHARED_TRIP_2;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    CommunityAccess access;

    @BeforeEach
    @AfterEach
    void reset() {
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
    void hideTwiceThenUndoTwice() throws Exception {
        for (int i = 0; i < 2; i++) {
            mvc.perform(authed(put(path(SHARED_1)), TOKEN_USER_B))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.isHidden").value(true));
        }
        assertThat(rows("account_id = ? AND shared_trip_id = ?", USER_B, SHARED_1)).isEqualTo(1);
        for (int i = 0; i < 2; i++) {
            mvc.perform(authed(delete(path(SHARED_1)), TOKEN_USER_B))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.isHidden").value(false));
        }
        assertThat(rows("true")).isZero();
    }

    // TC-02
    @Test
    void linkPostNotOpened_orUnknownId_returns404() throws Exception {
        mvc.perform(authed(put(path(SHARED_2)), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"))
                .andExpect(jsonPath("$.error.messageVi").value("Không tìm thấy bài đăng."));
        mvc.perform(authed(put(path(UUID.randomUUID())), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        mvc.perform(authed(put(ApiPaths.COMMUNITY_HIDDEN_POST.replace("{postId}", "not-a-uuid")), TOKEN_USER_A))
                .andExpect(status().isNotFound());
        assertThat(rows("true")).isZero();
    }

    // TC-02 (chặn hai chiều = không xem được)
    @Test
    void blockedAuthor_returns404() throws Exception {
        mvc.perform(authed(put(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", USER_B.toString())), TOKEN_USER_A))
                .andExpect(status().isOk());
        mvc.perform(authed(put(path(SHARED_1)), TOKEN_USER_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        assertThat(rows("true")).isZero();
    }

    // TC-03
    @Test
    void deletingAccount_removesItsHiddenRows() throws Exception {
        UUID newId = register(mvc, TOKEN_GOOGLE_NEW);
        mvc.perform(authed(put(path(SHARED_1)), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());
        mvc.perform(authed(put(path(SHARED_1)), TOKEN_USER_B)).andExpect(status().isOk());
        assertThat(rows("account_id = ?", newId)).isEqualTo(1);

        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());

        assertThat(rows("account_id = ?", newId)).isZero();
        assertThat(rows("account_id = ?", USER_B)).isEqualTo(1);
    }

    // TC-04
    @Test
    void hiddenRows_onlyForTheCaller() throws Exception {
        UUID other = register(mvc, TOKEN_GOOGLE_NEW);
        mvc.perform(authed(put(path(SHARED_1)), TOKEN_USER_B)).andExpect(status().isOk());

        assertThat(access.hiddenPosts(USER_B)).containsExactly(SHARED_1);
        assertThat(access.hiddenPosts(other)).isEmpty();

        mvc.perform(authed(delete(path(SHARED_1)), TOKEN_GOOGLE_NEW))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isHidden").value(false));
        assertThat(access.hiddenPosts(USER_B)).containsExactly(SHARED_1);
    }

    static String path(UUID postId) {
        return ApiPaths.COMMUNITY_HIDDEN_POST.replace("{postId}", postId.toString());
    }

    private int rows(String where, Object... args) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM community_hidden_post WHERE " + where, Integer.class,
                args);
        return n == null ? 0 : n;
    }
}
