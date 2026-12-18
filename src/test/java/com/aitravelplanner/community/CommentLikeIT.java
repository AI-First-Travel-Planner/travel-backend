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

/** TASK-058 · FR-BE-54 · {@code community-api.md} v0.1.2 §2.8 (comment like), §3.6. C = google-new. */
@WebLayerTest
class CommentLikeIT {

    static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    static final UUID SHARED_1 = CommunityMockSeeder.SHARED_TRIP_1;
    static final UUID SHARED_2 = CommunityMockSeeder.SHARED_TRIP_2;
    static final UUID SHARED_3 = CommunityMockSeeder.SHARED_TRIP_3;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @BeforeEach
    void setUp() {
        reset();
        jdbc.update("DELETE FROM community_comment");
    }

    @AfterEach
    void reset() {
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
    void likeTwiceThenUnlike() throws Exception {
        UUID x = comment(SHARED_1, TOKEN_USER_A, null);
        for (int i = 0; i < 2; i++) {
            like(SHARED_1, x, TOKEN_USER_B)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.isLiked").value(true))
                    .andExpect(jsonPath("$.data.likeCount").value(1));
        }
        assertThat(count("SELECT count(*) FROM community_comment_like WHERE comment_id = ?", x)).isEqualTo(1);
        for (int i = 0; i < 2; i++) {
            unlike(SHARED_1, x, TOKEN_USER_B)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.isLiked").value(false))
                    .andExpect(jsonPath("$.data.likeCount").value(0));
        }
    }

    // TC-02
    @Test
    void commentOfOtherPost_orUnknown_404_postNotVisible_404() throws Exception {
        UUID onOther = comment(SHARED_3, TOKEN_USER_A, null);
        like(SHARED_1, onOther, TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_COMMENT_NOT_FOUND"));
        unlike(SHARED_1, onOther, TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_COMMENT_NOT_FOUND"));
        like(SHARED_1, UUID.randomUUID(), TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_COMMENT_NOT_FOUND"));
        mvc.perform(authed(put(ApiPaths.COMMUNITY_POST_COMMENT_LIKE.replace("{postId}", SHARED_1.toString())
                        .replace("{commentId}", "not-a-uuid")), TOKEN_USER_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_COMMENT_NOT_FOUND"));

        UUID onLink = comment(SHARED_2, TOKEN_USER_B, null);
        like(SHARED_2, onLink, TOKEN_USER_A)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        unlike(SHARED_2, onLink, TOKEN_USER_A)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        assertThat(count("SELECT count(*) FROM community_comment_like")).isZero();
    }

    // TC-02 (tác giả chặn hai chiều)
    @Test
    void blockedAuthor_404() throws Exception {
        UUID userC = register(mvc, TOKEN_GOOGLE_NEW);
        UUID ofC = comment(SHARED_1, TOKEN_GOOGLE_NEW, null);
        mvc.perform(authed(put(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", USER_B.toString())), TOKEN_GOOGLE_NEW))
                .andExpect(status().isOk());

        like(SHARED_1, ofC, TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_COMMENT_NOT_FOUND"));
        assertThat(count("SELECT count(*) FROM community_comment_like")).isZero();
        assertThat(userC).isNotNull();
    }

    // TC-03
    @Test
    void deletingAccount_decreasesLikeCount() throws Exception {
        register(mvc, TOKEN_GOOGLE_NEW);
        UUID x = comment(SHARED_1, TOKEN_USER_A, null);
        like(SHARED_1, x, TOKEN_GOOGLE_NEW).andExpect(jsonPath("$.data.likeCount").value(1));
        like(SHARED_1, x, TOKEN_USER_B).andExpect(jsonPath("$.data.likeCount").value(2));

        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());

        list(SHARED_1, TOKEN_USER_B)
                .andExpect(jsonPath("$.data[0].id").value(x.toString()))
                .andExpect(jsonPath("$.data[0].likeCount").value(1));
    }

    // TC-04
    @Test
    void list_likeCountAndIsLikedPerCaller() throws Exception {
        register(mvc, TOKEN_GOOGLE_NEW);
        UUID x = comment(SHARED_1, TOKEN_USER_A, null);
        UUID reply = comment(SHARED_1, TOKEN_USER_B, x);
        UUID other = comment(SHARED_1, TOKEN_USER_B, null);
        like(SHARED_1, x, TOKEN_USER_B).andExpect(status().isOk());
        like(SHARED_1, x, TOKEN_GOOGLE_NEW).andExpect(status().isOk());
        like(SHARED_1, reply, TOKEN_USER_A).andExpect(status().isOk());

        list(SHARED_1, TOKEN_USER_B)
                .andExpect(jsonPath("$.data[0].id").value(x.toString()))
                .andExpect(jsonPath("$.data[0].likeCount").value(2))
                .andExpect(jsonPath("$.data[0].isLiked").value(true))
                .andExpect(jsonPath("$.data[0].replies[0].likeCount").value(1))
                .andExpect(jsonPath("$.data[0].replies[0].isLiked").value(false))
                .andExpect(jsonPath("$.data[1].id").value(other.toString()))
                .andExpect(jsonPath("$.data[1].likeCount").value(0))
                .andExpect(jsonPath("$.data[1].isLiked").value(false));
        list(SHARED_1, TOKEN_USER_A)
                .andExpect(jsonPath("$.data[0].likeCount").value(2))
                .andExpect(jsonPath("$.data[0].isLiked").value(false))
                .andExpect(jsonPath("$.data[0].replies[0].isLiked").value(true));
    }

    private ResultActions like(UUID postId, UUID commentId, String token) throws Exception {
        return mvc.perform(authed(put(likePath(postId, commentId)), token));
    }

    private ResultActions unlike(UUID postId, UUID commentId, String token) throws Exception {
        return mvc.perform(authed(delete(likePath(postId, commentId)), token));
    }

    private ResultActions list(UUID postId, String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_POST_COMMENTS.replace("{postId}", postId.toString())), token));
    }

    private UUID comment(UUID postId, String token, UUID replyTo) throws Exception {
        String body = replyTo == null ? "{\"content\":\"x\"}"
                : "{\"content\":\"x\",\"replyToCommentId\":\"" + replyTo + "\"}";
        MockHttpServletResponse r = mvc.perform(authed(post(ApiPaths.COMMUNITY_POST_COMMENTS
                        .replace("{postId}", postId.toString())), token)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        return UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.id"));
    }

    static String likePath(UUID postId, UUID commentId) {
        return ApiPaths.COMMUNITY_POST_COMMENT_LIKE.replace("{postId}", postId.toString())
                .replace("{commentId}", commentId.toString());
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
