package com.aitravelplanner.community;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_UNVERIFIED;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-046 · FR-BE-47 · {@code community-api.md} v0.1.1 §2.1 (me/profile, availability).
 * {@code mock:user} của contract §5 = {@code TOKEN_USER_A}; {@code mock:user-2} = {@code TOKEN_USER_B}.
 */
@WebLayerTest
class CommunityMyProfileIT {

    private static final String CONSENT_OK = "{\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}}";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void reset() {
        // Số đếm theo dõi của hồ sơ trống là 0 khi không ai theo dõi; dữ liệu mẫu theo dõi (TASK-047) do CommunityFollowIT kiểm.
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile WHERE account_id <> ?", MockAccountSeeder.USER_B_ID);
        jdbc.update("UPDATE community_profile SET display_name = 'Mock User 2', username = 'mock_user_2', bio = NULL, "
                + "profile_visibility = 'public' WHERE account_id = ?", MockAccountSeeder.USER_B_ID);
        TestData.reset(jdbc);
    }

    // TC-01
    @Test
    void neverSaved_returnsEmptyPrivateProfile() throws Exception {
        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_PROFILE), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.accountId").value(MockAccountSeeder.USER_A_ID.toString()))
                .andExpect(jsonPath("$.data.displayName").isEmpty())
                .andExpect(jsonPath("$.data.username").isEmpty())
                .andExpect(jsonPath("$.data.bio").isEmpty())
                .andExpect(jsonPath("$.data.profileVisibility").value("private"))
                .andExpect(jsonPath("$.data.followerCount").value(0))
                .andExpect(jsonPath("$.data.followingCount").value(0))
                .andExpect(jsonPath("$.data.likeCount").value(0))
                .andExpect(jsonPath("$.data.isMe").value(true))
                .andExpect(jsonPath("$.data.isFollowing").value(false))
                .andExpect(jsonPath("$.data.isFollowedBy").value(false))
                .andExpect(jsonPath("$.data.isBlocked").value(false))
                .andExpect(jsonPath("$.data.isAuthorHidden").value(false))
                .andExpect(jsonPath("$.data", org.hamcrest.Matchers.aMapWithSize(14)));
    }

    // TC-02
    @Test
    void put_trimsDisplayName_lowercasesUsername_defaultsPrivate() throws Exception {
        mvc.perform(putProfile(TOKEN_USER_A, "{\"displayName\":\"  Bình  \",\"username\":\"Binh_Ng\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("Bình"))
                .andExpect(jsonPath("$.data.username").value("binh_ng"))
                .andExpect(jsonPath("$.data.bio").isEmpty())
                .andExpect(jsonPath("$.data.profileVisibility").value("private"));

        mvc.perform(authed(get(ApiPaths.COMMUNITY_ME_PROFILE), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.displayName").value("Bình"))
                .andExpect(jsonPath("$.data.username").value("binh_ng"));
    }

    @Test
    void put_missingVisibilityKeepsOld_nullBioClears() throws Exception {
        mvc.perform(putProfile(TOKEN_USER_A,
                        "{\"displayName\":\"A\",\"username\":\"user_a\",\"bio\":\"Xin chào\",\"profileVisibility\":\"public\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bio").value("Xin chào"))
                .andExpect(jsonPath("$.data.profileVisibility").value("public"));

        mvc.perform(putProfile(TOKEN_USER_A, "{\"displayName\":\"A\",\"username\":\"user_a\",\"bio\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bio").isEmpty())
                .andExpect(jsonPath("$.data.profileVisibility").value("public"));
    }

    @Test
    void blankBioBecomesNull_emojiCountAsOneCharacter() throws Exception {
        String emoji = "\uD83D\uDE00";
        mvc.perform(putProfile(TOKEN_USER_A, "{\"displayName\":\"" + emoji.repeat(50) + "\",\"username\":\"emoji_user\","
                        + "\"bio\":\"   \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bio").isEmpty());

        mvc.perform(putProfile(TOKEN_USER_A, "{\"displayName\":\"" + emoji.repeat(51) + "\",\"username\":\"emoji_user\","
                        + "\"bio\":\"" + emoji.repeat(281) + "\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[*].field", containsInAnyOrder("displayName", "bio")));
    }

    // TC-03
    @Test
    void usernameTakenByOther_caseInsensitive_returns409() throws Exception {
        mvc.perform(putProfile(TOKEN_USER_A, "{\"displayName\":\"A\",\"username\":\"MOCK_USER_2\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_USERNAME_TAKEN"))
                .andExpect(jsonPath("$.error.messageVi").value("Tên này đã có người dùng."));
        assertThat(count("SELECT count(*) FROM community_profile WHERE account_id = ?", MockAccountSeeder.USER_A_ID))
                .isZero();
    }

    @Test
    void ownUsername_canBeSavedAgain() throws Exception {
        mvc.perform(putProfile(TOKEN_USER_B, "{\"displayName\":\"Hai\",\"username\":\"Mock_User_2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("mock_user_2"))
                .andExpect(jsonPath("$.data.profileVisibility").value("public"));
    }

    // TC-04
    @Test
    void invalidFields_return422WithFieldErrors() throws Exception {
        mvc.perform(putProfile(TOKEN_USER_A, "{\"displayName\":\"" + "x".repeat(51) + "\",\"username\":\"ab\",\"bio\":\""
                        + "y".repeat(281) + "\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.fieldErrors[*].field",
                        containsInAnyOrder("displayName", "username", "bio")));

        mvc.perform(putProfile(TOKEN_USER_A, "{\"displayName\":\"   \",\"username\":\"bình\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[*].field",
                        containsInAnyOrder("displayName", "username")));

        mvc.perform(putProfile(TOKEN_USER_A, "{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[*].field",
                        containsInAnyOrder("displayName", "username")));

        mvc.perform(putProfile(TOKEN_USER_A, "{\"displayName\":\"A\",\"username\":\"abc\",\"profileVisibility\":\"friends\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[*].field", containsInAnyOrder("profileVisibility")));

        assertThat(count("SELECT count(*) FROM community_profile WHERE account_id = ?", MockAccountSeeder.USER_A_ID))
                .isZero();
    }

    @Test
    void wrongJsonType_returns400() throws Exception {
        mvc.perform(putProfile(TOKEN_USER_A, "{\"displayName\":1,\"username\":\"abc\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_BAD_REQUEST"));
    }

    // TC-05
    @Test
    void concurrentSameUsername_oneWins() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (String token : List.of(TOKEN_USER_A, TOKEN_USER_UNVERIFIED)) {
                Callable<Integer> call = () -> {
                    start.await();
                    return mvc.perform(putProfile(token, "{\"displayName\":\"X\",\"username\":\"race_name\"}"))
                            .andReturn().getResponse().getStatus();
                };
                results.add(pool.submit(call));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : results) {
                statuses.add(f.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
            assertThat(count("SELECT count(*) FROM community_profile WHERE username = 'race_name'")).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    // TC-06
    @Test
    void availability() throws Exception {
        mvc.perform(authed(get(ApiPaths.COMMUNITY_USERNAME_AVAILABILITY, "MOCK_USER_2"), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("mock_user_2"))
                .andExpect(jsonPath("$.data.isAvailable").value(false));

        mvc.perform(authed(get(ApiPaths.COMMUNITY_USERNAME_AVAILABILITY, "mock_user_2"), TOKEN_USER_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isAvailable").value(true));

        mvc.perform(authed(get(ApiPaths.COMMUNITY_USERNAME_AVAILABILITY, "free_name"), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isAvailable").value(true));

        mvc.perform(authed(get(ApiPaths.COMMUNITY_USERNAME_AVAILABILITY, "a-b"), TOKEN_USER_A))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
    }

    @Test
    void unauthenticated_returns401() throws Exception {
        mvc.perform(get(ApiPaths.COMMUNITY_ME_PROFILE)).andExpect(status().isUnauthorized());
    }

    // TC-07
    @Test
    void deletingAccount_removesProfile() throws Exception {
        MockHttpServletResponse created = mvc.perform(authed(post(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(CONSENT_OK)).andReturn().getResponse();
        assertThat(created.getStatus()).isEqualTo(201);
        UUID accountId = UUID.fromString(JsonPath.read(created.getContentAsString(), "$.data.id"));

        mvc.perform(putProfile(TOKEN_GOOGLE_NEW, "{\"displayName\":\"Mới\",\"username\":\"new_user\"}"))
                .andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM community_profile WHERE account_id = ?", accountId)).isEqualTo(1);

        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM community_profile WHERE account_id = ?", accountId)).isZero();
    }

    private static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String token) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private static MockHttpServletRequestBuilder putProfile(String token, String body) {
        return authed(put(ApiPaths.COMMUNITY_ME_PROFILE), token)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
