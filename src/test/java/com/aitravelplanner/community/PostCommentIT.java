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
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-057 · FR-BE-54, FR-BE-50 · {@code community-api.md} v0.1.2 §2.4 ({@code comment}), §2.8 (comments), §3.6, §4,
 * §5. Bài {@code …c0001} (public của A), {@code …c0002} (link của B), {@code …c0003} (public của A). C = google-new.
 */
@WebLayerTest
class PostCommentIT {

    static final UUID USER_A = CommunityMockSeeder.MOCK_USER_A_ID;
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
        // Bình luận mẫu §5 chỉ dùng ở mockData_*; các ca khác bắt đầu từ bài không có bình luận.
        jdbc.update("DELETE FROM community_comment");
    }

    @AfterEach
    void reset() {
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

    // §5 dữ liệu mẫu: c0001 có 2 bình luận gốc, 1 câu trả lời
    @Test
    void mockData_twoRootsOneReply() throws Exception {
        seeder.seed();
        list(SHARED_1, TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(CommunityMockSeeder.COMMENT_1.toString()))
                .andExpect(jsonPath("$.data[0].postId").value(SHARED_1.toString()))
                .andExpect(jsonPath("$.data[0].parentCommentId").isEmpty())
                .andExpect(jsonPath("$.data[0].author.accountId").value(USER_B.toString()))
                .andExpect(jsonPath("$.data[0].likeCount").value(0))
                .andExpect(jsonPath("$.data[0].isLiked").value(false))
                .andExpect(jsonPath("$.data[0].canDelete").value(true))
                .andExpect(jsonPath("$.data[0].replies.length()").value(1))
                .andExpect(jsonPath("$.data[0].replies[0].id").value(CommunityMockSeeder.COMMENT_3.toString()))
                .andExpect(jsonPath("$.data[0].replies[0].parentCommentId")
                        .value(CommunityMockSeeder.COMMENT_1.toString()))
                .andExpect(jsonPath("$.data[0].replies[0].canDelete").value(false))
                .andExpect(jsonPath("$.data[0].replies[0].replies").isEmpty())
                .andExpect(jsonPath("$.data[1].id").value(CommunityMockSeeder.COMMENT_2.toString()))
                .andExpect(jsonPath("$.data[1].canDelete").value(false))
                .andExpect(jsonPath("$.data[1].replies.length()").value(0))
                .andExpect(jsonPath("$.pagination.total").value(2));
        // Chủ bài xoá được mọi bình luận trên bài mình.
        list(SHARED_1, TOKEN_USER_A)
                .andExpect(jsonPath("$.data[0].canDelete").value(true))
                .andExpect(jsonPath("$.data[0].replies[0].canDelete").value(true))
                .andExpect(jsonPath("$.data[1].canDelete").value(true));
        view(SHARED_1, TOKEN_USER_B).andExpect(jsonPath("$.data.commentCount").value(3));
    }

    // TC-01
    @Test
    void replyToReply_attachesToRoot_parentOnOtherPost_422() throws Exception {
        UUID userC = register(mvc, TOKEN_GOOGLE_NEW);
        MockHttpServletResponse root = create(SHARED_1, TOKEN_USER_B, "{\"content\":\"  Đẹp quá  \"}");
        assertThat(root.getStatus()).isEqualTo(201);
        UUID rootId = id(root);
        assertThat((String) JsonPath.read(root.getContentAsString(), "$.data.content")).isEqualTo("Đẹp quá");
        assertThat((Object) JsonPath.read(root.getContentAsString(), "$.data.parentCommentId")).isNull();
        assertThat((Integer) JsonPath.read(root.getContentAsString(), "$.data.replies.length()")).isZero();
        assertThat((String) JsonPath.read(root.getContentAsString(), "$.data.author.accountId"))
                .isEqualTo(USER_B.toString());
        assertThat((Boolean) JsonPath.read(root.getContentAsString(), "$.data.canDelete")).isTrue();

        MockHttpServletResponse reply = create(SHARED_1, TOKEN_GOOGLE_NEW,
                "{\"content\":\"Đồng ý\",\"replyToCommentId\":\"" + rootId + "\"}");
        assertThat(reply.getStatus()).isEqualTo(201);
        assertThat((String) JsonPath.read(reply.getContentAsString(), "$.data.parentCommentId"))
                .isEqualTo(rootId.toString());
        assertThat((Object) JsonPath.read(reply.getContentAsString(), "$.data.replies")).isNull();

        MockHttpServletResponse third = create(SHARED_1, TOKEN_USER_B,
                "{\"content\":\"Cảm ơn\",\"replyToCommentId\":\"" + id(reply) + "\"}");
        assertThat(third.getStatus()).isEqualTo(201);
        assertThat((String) JsonPath.read(third.getContentAsString(), "$.data.parentCommentId"))
                .isEqualTo(rootId.toString());

        list(SHARED_1, TOKEN_USER_B)
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].replies.length()").value(2))
                .andExpect(jsonPath("$.data[0].replies[0].author.accountId").value(userC.toString()))
                .andExpect(jsonPath("$.data[0].replies[1].id").value(id(third).toString()));

        UUID onOther = id(create(SHARED_3, TOKEN_USER_B, "{\"content\":\"Bài khác\"}"));
        createReq(SHARED_1, TOKEN_USER_B, "{\"content\":\"x\",\"replyToCommentId\":\"" + onOther + "\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_COMMENT_PARENT_INVALID"))
                .andExpect(jsonPath("$.error.messageVi").value("Không trả lời được bình luận này."));
        createReq(SHARED_1, TOKEN_USER_B, "{\"content\":\"x\",\"replyToCommentId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_COMMENT_PARENT_INVALID"));
        assertThat(count("SELECT count(*) FROM community_comment WHERE shared_trip_id = ?", SHARED_1)).isEqualTo(3);
    }

    // TC-02
    @Test
    void contentValidation_andIdempotency() throws Exception {
        createReq(SHARED_1, TOKEN_USER_B, "{\"content\":\"   \"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        createReq(SHARED_1, TOKEN_USER_B, "{\"content\":\"" + "a".repeat(301) + "\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        createReq(SHARED_1, TOKEN_USER_B, "{}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        createReq(SHARED_1, TOKEN_USER_B, "{\"content\":\"x\",\"replyToCommentId\":\"not-a-uuid\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        assertThat(count("SELECT count(*) FROM community_comment")).isZero();

        assertThat(create(SHARED_1, TOKEN_USER_B, "{\"content\":\" " + "a".repeat(300) + " \"}").getStatus())
                .isEqualTo(201);

        String key = UUID.randomUUID().toString();
        MockHttpServletResponse first = mvc.perform(authed(post(commentsPath(SHARED_1)), TOKEN_USER_B)
                .header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"Một lần\"}")).andReturn().getResponse();
        MockHttpServletResponse again = mvc.perform(authed(post(commentsPath(SHARED_1)), TOKEN_USER_B)
                .header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"Một lần\"}")).andReturn().getResponse();
        assertThat(first.getStatus()).isEqualTo(201);
        assertThat(again.getStatus()).isEqualTo(201);
        assertThat(id(again)).isEqualTo(id(first));
        assertThat(count("SELECT count(*) FROM community_comment WHERE content = 'Một lần'")).isEqualTo(1);

        mvc.perform(authed(post(commentsPath(SHARED_1)), TOKEN_USER_B)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"Không key\"}"))
                .andExpect(status().is4xxClientError());
        assertThat(count("SELECT count(*) FROM community_comment WHERE content = 'Không key'")).isZero();
    }

    // TC-03
    @Test
    void delete_strangerGets404_ownerDeletesRootAndReplies() throws Exception {
        register(mvc, TOKEN_GOOGLE_NEW);
        UUID root = id(create(SHARED_1, TOKEN_USER_B, "{\"content\":\"Gốc\"}"));
        UUID reply = id(create(SHARED_1, TOKEN_USER_B,
                "{\"content\":\"Trả lời\",\"replyToCommentId\":\"" + root + "\"}"));

        mvc.perform(authed(delete(commentPath(SHARED_1, root)), TOKEN_GOOGLE_NEW))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_COMMENT_NOT_FOUND"))
                .andExpect(jsonPath("$.error.messageVi").value("Không tìm thấy bình luận."));
        mvc.perform(authed(delete(commentPath(SHARED_1, UUID.randomUUID())), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_COMMENT_NOT_FOUND"));
        // Bình luận không thuộc bài trong đường dẫn.
        mvc.perform(authed(delete(commentPath(SHARED_3, root)), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_COMMENT_NOT_FOUND"));
        assertThat(count("SELECT count(*) FROM community_comment")).isEqualTo(2);

        mvc.perform(authed(delete(commentPath(SHARED_1, root)), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletedAt").isNotEmpty());
        assertThat(count("SELECT count(*) FROM community_comment WHERE id IN (?, ?)", root, reply)).isZero();
        list(SHARED_1, TOKEN_USER_B).andExpect(jsonPath("$.data.length()").value(0));
    }

    // TC-03 (người viết xoá câu trả lời của mình)
    @Test
    void authorDeletesOwnReply() throws Exception {
        UUID root = id(create(SHARED_1, TOKEN_USER_A, "{\"content\":\"Gốc\"}"));
        UUID reply = id(create(SHARED_1, TOKEN_USER_B,
                "{\"content\":\"Trả lời\",\"replyToCommentId\":\"" + root + "\"}"));
        mvc.perform(authed(delete(commentPath(SHARED_1, reply)), TOKEN_USER_B)).andExpect(status().isOk());
        list(SHARED_1, TOKEN_USER_B)
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].replies.length()").value(0));
    }

    // TC-04
    @Test
    void reportedComment_hiddenOnlyForReporter() throws Exception {
        register(mvc, TOKEN_GOOGLE_NEW);
        UUID ofC = id(create(SHARED_1, TOKEN_GOOGLE_NEW, "{\"content\":\"Của C\"}"));
        id(create(SHARED_1, TOKEN_USER_A, "{\"content\":\"Trả lời C\",\"replyToCommentId\":\"" + ofC + "\"}"));
        UUID ofA = id(create(SHARED_1, TOKEN_USER_A, "{\"content\":\"Của A\"}"));

        report(TOKEN_USER_B, ofC).andExpect(status().isCreated());

        list(SHARED_1, TOKEN_USER_B)
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(ofA.toString()))
                .andExpect(jsonPath("$.pagination.total").value(1));
        list(SHARED_1, TOKEN_GOOGLE_NEW)
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(ofC.toString()))
                .andExpect(jsonPath("$.data[0].replies.length()").value(1));
        // Vẫn tính số đếm.
        view(SHARED_1, TOKEN_USER_B).andExpect(jsonPath("$.data.commentCount").value(3));
    }

    // TC-04 (tác giả chặn hai chiều không hiện)
    @Test
    void blockedAuthor_commentsHidden() throws Exception {
        UUID userC = register(mvc, TOKEN_GOOGLE_NEW);
        id(create(SHARED_1, TOKEN_GOOGLE_NEW, "{\"content\":\"Của C\"}"));
        mvc.perform(authed(put(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", userC.toString())), TOKEN_USER_B))
                .andExpect(status().isOk());

        list(SHARED_1, TOKEN_USER_B).andExpect(jsonPath("$.data.length()").value(0));
        list(SHARED_1, TOKEN_USER_A).andExpect(jsonPath("$.data.length()").value(1));
    }

    // Review: không trả lời được bình luận mình không thấy (chặn hai chiều, đã báo cáo).
    @Test
    void replyToHiddenParent_422() throws Exception {
        UUID userC = register(mvc, TOKEN_GOOGLE_NEW);
        UUID ofC = id(create(SHARED_1, TOKEN_GOOGLE_NEW, "{\"content\":\"Của C\"}"));
        UUID ofA = id(create(SHARED_1, TOKEN_USER_A, "{\"content\":\"Của A\"}"));
        mvc.perform(authed(put(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", USER_B.toString())), TOKEN_GOOGLE_NEW))
                .andExpect(status().isOk());
        report(TOKEN_USER_B, ofA).andExpect(status().isCreated());

        createReq(SHARED_1, TOKEN_USER_B, "{\"content\":\"x\",\"replyToCommentId\":\"" + ofC + "\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_COMMENT_PARENT_INVALID"));
        createReq(SHARED_1, TOKEN_USER_B, "{\"content\":\"x\",\"replyToCommentId\":\"" + ofA + "\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_COMMENT_PARENT_INVALID"));
        assertThat(count("SELECT count(*) FROM community_comment WHERE author_id = ?", USER_B)).isZero();
        assertThat(userC).isNotNull();
    }

    // Review: ký tự NUL trong nội dung là lỗi dữ liệu vào, không phải bài không có.
    @Test
    void nulCharacterInContent_422() throws Exception {
        createReq(SHARED_1, TOKEN_USER_B, "{\"content\":\"abc\\u0000\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        assertThat(count("SELECT count(*) FROM community_comment")).isZero();
    }

    // TC-05
    @Test
    void reportOwnComment_422() throws Exception {
        UUID mine = id(create(SHARED_1, TOKEN_USER_B, "{\"content\":\"Của B\"}"));
        report(TOKEN_USER_B, mine)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_REPORT_SELF"));
        report(TOKEN_USER_B, UUID.randomUUID())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_REPORT_TARGET_NOT_FOUND"));
    }

    // TC-05 (bình luận trên bài không xem được)
    @Test
    void reportCommentOnInvisiblePost_404() throws Exception {
        UUID onLink = id(create(SHARED_2, TOKEN_USER_B, "{\"content\":\"Bài link\"}"));
        report(TOKEN_USER_A, onLink)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_REPORT_TARGET_NOT_FOUND"));
    }

    // TC-06
    @Test
    void linkPostNotOpened_404() throws Exception {
        UUID onLink = id(create(SHARED_2, TOKEN_USER_B, "{\"content\":\"Bài link\"}"));
        list(SHARED_2, TOKEN_USER_A)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"))
                .andExpect(jsonPath("$.error.messageVi").value("Không tìm thấy bài đăng."));
        createReq(SHARED_2, TOKEN_USER_A, "{\"content\":\"x\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        mvc.perform(authed(delete(commentPath(SHARED_2, onLink)), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        list(UUID.randomUUID(), TOKEN_USER_A).andExpect(status().isNotFound());
        mvc.perform(authed(get(ApiPaths.COMMUNITY_POST_COMMENTS.replace("{postId}", "not-a-uuid")), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        assertThat(count("SELECT count(*) FROM community_comment")).isEqualTo(1);
    }

    // TC-07
    @Test
    void commentCount_onSharedTripAndList() throws Exception {
        UUID root = id(create(SHARED_1, TOKEN_USER_B, "{\"content\":\"1\"}"));
        create(SHARED_1, TOKEN_USER_A, "{\"content\":\"2\",\"replyToCommentId\":\"" + root + "\"}");
        create(SHARED_1, TOKEN_USER_A, "{\"content\":\"3\"}");
        create(SHARED_3, TOKEN_USER_B, "{\"content\":\"khác\"}");

        view(SHARED_1, TOKEN_USER_B).andExpect(jsonPath("$.data.commentCount").value(3));
        view(SHARED_3, TOKEN_USER_B).andExpect(jsonPath("$.data.commentCount").value(1));
        // Danh sách dựng theo lô (bảng tin).
        mvc.perform(authed(get(ApiPaths.COMMUNITY_FEED).param("tab", "for_you"), TOKEN_USER_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.sharedTrip.id == '" + SHARED_1 + "')].sharedTrip.commentCount")
                        .value(3))
                .andExpect(jsonPath("$.data[?(@.sharedTrip.id == '" + SHARED_3 + "')].sharedTrip.commentCount")
                        .value(1));
    }

    // TC-08
    @Test
    void deletingAccount_removesItsComments() throws Exception {
        UUID userC = register(mvc, TOKEN_GOOGLE_NEW);
        create(SHARED_1, TOKEN_GOOGLE_NEW, "{\"content\":\"Của C\"}");
        create(SHARED_1, TOKEN_USER_B, "{\"content\":\"Của B\"}");
        assertThat(count("SELECT count(*) FROM community_comment WHERE author_id = ?", userC)).isEqualTo(1);

        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM community_comment WHERE author_id = ?", userC)).isZero();
        list(SHARED_1, TOKEN_USER_B).andExpect(jsonPath("$.data.length()").value(1));
    }

    // Phân trang theo gốc, tham số sai
    @Test
    void pagination_byRoots() throws Exception {
        UUID first = id(create(SHARED_1, TOKEN_USER_B, "{\"content\":\"1\"}"));
        create(SHARED_1, TOKEN_USER_A, "{\"content\":\"r\",\"replyToCommentId\":\"" + first + "\"}");
        UUID second = id(create(SHARED_1, TOKEN_USER_B, "{\"content\":\"2\"}"));
        UUID third = id(create(SHARED_1, TOKEN_USER_B, "{\"content\":\"3\"}"));

        mvc.perform(authed(get(commentsPath(SHARED_1)).param("limit", "1").param("offset", "1"), TOKEN_USER_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(second.toString()))
                .andExpect(jsonPath("$.pagination.total").value(3));
        list(SHARED_1, TOKEN_USER_B)
                .andExpect(jsonPath("$.data[0].id").value(first.toString()))
                .andExpect(jsonPath("$.data[2].id").value(third.toString()))
                .andExpect(jsonPath("$.data[2]", not(hasKey("version"))));
        mvc.perform(authed(get(commentsPath(SHARED_1)).param("limit", "51"), TOKEN_USER_B))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(authed(get(commentsPath(SHARED_1)).param("offset", "-1"), TOKEN_USER_B))
                .andExpect(status().isUnprocessableEntity());
    }

    private ResultActions list(UUID postId, String token) throws Exception {
        return mvc.perform(authed(get(commentsPath(postId)), token));
    }

    private ResultActions view(UUID sharedTripId, String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_SHARED_TRIP
                .replace("{sharedTripId}", sharedTripId.toString())), token));
    }

    private ResultActions createReq(UUID postId, String token, String body) throws Exception {
        return mvc.perform(authed(post(commentsPath(postId)), token)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private MockHttpServletResponse create(UUID postId, String token, String body) throws Exception {
        MockHttpServletResponse r = createReq(postId, token, body).andReturn().getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
        return r;
    }

    private ResultActions report(String token, UUID commentId) throws Exception {
        return mvc.perform(authed(post(ApiPaths.COMMUNITY_REPORTS), token)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetType\":\"comment\",\"targetId\":\"" + commentId + "\",\"reason\":\"spam\"}"));
    }

    private static UUID id(MockHttpServletResponse r) throws Exception {
        return UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.id"));
    }

    static String commentsPath(UUID postId) {
        return ApiPaths.COMMUNITY_POST_COMMENTS.replace("{postId}", postId.toString());
    }

    static String commentPath(UUID postId, UUID commentId) {
        return ApiPaths.COMMUNITY_POST_COMMENT.replace("{postId}", postId.toString())
                .replace("{commentId}", commentId.toString());
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
