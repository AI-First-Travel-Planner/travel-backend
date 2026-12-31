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
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_MAIL_DOWN;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-215 · FR-BE-47 · {@code community-api.md} v0.5 §2.1. Người tìm là A ({@code mock:user-a}). Bộ đếm lượt
 * nằm trong bộ nhớ, sống qua các test, nên test giới hạn dùng riêng {@code mock:mail-down}.
 */
@WebLayerTest
class ProfileSearchIT {

    private static final UUID A = MockAccountSeeder.USER_A_ID;
    private static final UUID B = MockAccountSeeder.USER_B_ID;
    private static final UUID C = MockAccountSeeder.USER_UNVERIFIED_ID;
    private static final UUID D = MockAccountSeeder.MAIL_DOWN_ID;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @BeforeEach
    void people() {
        clear();
        profile(A, "Bình Tìm", "binh_tim", "public");
        profile(B, "Bình Nguyễn", "nguyenb", "public");
        profile(C, "Trần Cúc", "binh", "public");
        profile(D, "Hoà Bình", "hoa_d", "public");
    }

    @AfterEach
    void restore() {
        clear();
        TestData.reset(jdbc);
        seeder.seed();
    }

    // TC-01
    @Test
    void exactUsername_thenPrefix_thenContains_ignoringAccentsCaseAndAt() throws Exception {
        for (String q : new String[]{"binh", " @BÌNH "}) {
            search(TOKEN_USER_A, q).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[*].accountId", contains(C.toString(), B.toString(), D.toString())))
                    .andExpect(jsonPath("$.data[1].displayName").value("Bình Nguyễn"))
                    .andExpect(jsonPath("$.data[1].username").value("nguyenb"))
                    .andExpect(jsonPath("$.pagination.total").value(3));
        }
        mvc.perform(authed(get(ApiPaths.COMMUNITY_PROFILE_SEARCH).param("q", "binh").param("limit", "1")
                        .param("offset", "1"), TOKEN_USER_A))
                .andExpect(jsonPath("$.data[*].accountId", contains(B.toString())))
                .andExpect(jsonPath("$.pagination.total").value(3));
        search(TOKEN_USER_A, "a_").andExpect(jsonPath("$.data[*].accountId", contains(D.toString())));
        search(TOKEN_USER_A, "%%").andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    void connectedPeople_comeFirstInsideTheirGroup() throws Exception {
        profile(D, "Bình Yên", "hoa_d", "public");
        search(TOKEN_USER_A, "binh")
                .andExpect(jsonPath("$.data[*].accountId", contains(C.toString(), B.toString(), D.toString())));
        jdbc.update("INSERT INTO community_follow (follower_id, followee_id, created_at) VALUES (?, ?, now())", D, A);
        search(TOKEN_USER_A, "binh")
                .andExpect(jsonPath("$.data[*].accountId", contains(C.toString(), D.toString(), B.toString())));
    }

    // TC-02
    @Test
    void privateProfile_onlyByExactUsername() throws Exception {
        profile(B, "Bình Nguyễn", "nguyenb", "private");
        search(TOKEN_USER_A, "Bình Nguyễn").andExpect(jsonPath("$.data", hasSize(0)));
        search(TOKEN_USER_A, "nguyen").andExpect(jsonPath("$.data", hasSize(0)));
        search(TOKEN_USER_A, "@nguyenb").andExpect(jsonPath("$.data[*].accountId", contains(B.toString())));
    }

    @Test
    void blockedEitherWay_neverShown() throws Exception {
        jdbc.update("INSERT INTO community_block (blocker_id, blocked_id, created_at) VALUES (?, ?, now())", A, B);
        search(TOKEN_USER_A, "nguyenb").andExpect(jsonPath("$.data", hasSize(0)));
        search(TOKEN_USER_B, "binh_tim").andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.pagination.total").value(0));
    }

    // TC-03
    @Test
    void badQuery_422_andTooManyCalls_429() throws Exception {
        for (String q : new String[]{"a", " @a ", "a".repeat(51), "ab\u0000"}) {
            search(TOKEN_USER_A, q).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.error.details.fieldErrors[*].field", hasItem("q")));
        }
        for (int i = 0; i < 60; i++) {
            search(TOKEN_MAIL_DOWN, "zz").andExpect(status().isOk());
        }
        search(TOKEN_MAIL_DOWN, "zz").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("COMMON_RATE_LIMITED"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
        search(TOKEN_USER_B, "zz").andExpect(status().isOk());
    }

    private ResultActions search(String token, String q) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_PROFILE_SEARCH).param("q", q), token));
    }

    private void profile(UUID account, String name, String username, String visibility) {
        jdbc.update("UPDATE account SET display_name = ? WHERE id = ?", name, account);
        jdbc.update("INSERT INTO community_profile (account_id, username, profile_visibility, created_at, updated_at) "
                + "VALUES (?, ?, ?, now(), now()) ON CONFLICT (account_id) DO UPDATE SET username = EXCLUDED.username, "
                + "profile_visibility = EXCLUDED.profile_visibility", account, username, visibility);
    }

    private void clear() {
        jdbc.update("DELETE FROM community_block");
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile");
    }
}
