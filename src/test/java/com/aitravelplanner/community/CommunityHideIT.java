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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityBlockIT.blockPath;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-049 · FR-BE-49 · {@code community-api.md} v0.1.2 §2.3 (hidden-authors). */
@WebLayerTest
public class CommunityHideIT {

    static final String CONSENT_OK = "{\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}}";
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
    void hideTwiceThenShowTwice() throws Exception {
        for (int i = 0; i < 2; i++) {
            mvc.perform(authed(put(hidePath(USER_B)), TOKEN_USER_A))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.isHidden").value(true));
        }
        assertThat(rows("account_id = ? AND author_id = ?", USER_A, USER_B)).isEqualTo(1);
        for (int i = 0; i < 2; i++) {
            mvc.perform(authed(delete(hidePath(USER_B)), TOKEN_USER_A))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.isHidden").value(false));
        }
        assertThat(rows("true")).isZero();
    }

    // TC-02
    @Test
    void deletingEitherAccount_removesHideRows() throws Exception {
        UUID newId = register(mvc, TOKEN_GOOGLE_NEW);
        mvc.perform(authed(put(hidePath(USER_B)), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());
        mvc.perform(authed(put(hidePath(newId)), TOKEN_USER_A)).andExpect(status().isOk());
        assertThat(rows("account_id = ? OR author_id = ?", newId, newId)).isEqualTo(2);

        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());

        assertThat(rows("account_id = ? OR author_id = ?", newId, newId)).isZero();
    }

    // TC-03
    @Test
    void hidingSomeoneWhoBlockedMe_orUnknown_returns404() throws Exception {
        mvc.perform(authed(put(blockPath(USER_A)), TOKEN_USER_B)).andExpect(status().isOk());
        mvc.perform(authed(put(hidePath(USER_B)), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));

        UUID nobody = UUID.fromString("01900000-0000-7000-8000-00000000dead");
        mvc.perform(authed(put(hidePath(nobody)), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));
        assertThat(rows("true")).isZero();
    }

    @Test
    void hidingSelf_storesNothing() throws Exception {
        mvc.perform(authed(put(hidePath(USER_A)), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isHidden").value(false));
        assertThat(rows("true")).isZero();
    }

    static String hidePath(UUID id) {
        return ApiPaths.COMMUNITY_HIDDEN_AUTHOR.replace("{accountId}", id.toString());
    }

    public static UUID register(MockMvc mvc, String token) throws Exception {
        MockHttpServletResponse created = mvc.perform(authed(post(ApiPaths.ACCOUNT_ME), token)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(CONSENT_OK)).andReturn().getResponse();
        assertThat(created.getStatus()).isEqualTo(201);
        return UUID.fromString(JsonPath.read(created.getContentAsString(), "$.data.id"));
    }

    private int rows(String where, Object... args) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM community_hidden_author WHERE " + where, Integer.class,
                args);
        return n == null ? 0 : n;
    }
}
