package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.UUID;

import static com.aitravelplanner.community.CheckInFixtures.ATTRACTION;
import static com.aitravelplanner.community.CheckInFixtures.DA_NANG;
import static com.aitravelplanner.community.CheckInFixtures.DA_NANG_PLACE;
import static com.aitravelplanner.community.CheckInFixtures.HA_NOI;
import static com.aitravelplanner.community.CheckInFixtures.USER_A;
import static com.aitravelplanner.community.CheckInFixtures.USER_B;
import static com.aitravelplanner.community.CheckInFixtures.id;
import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-188 · FR-BE-65 · {@code community-api.md} v0.3 §2.7, §2.8, §2.10, §2.12: bài check-in ở bảng tin, thích, bình
 * luận, lưu, ẩn, báo cáo, thông báo. A có chuyến mẫu {@code public} {@code …c0001}; chuyến {@code …c0003} đã bỏ lịch.
 */
@WebLayerTest
class CheckInPostIT {

    private static final UUID SHARED = CommunityMockSeeder.SHARED_TRIP_1;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    MediaStorage storage;

    CheckInFixtures fx;

    @BeforeEach
    void setUp() {
        fx = new CheckInFixtures(mvc, jdbc, (MockMediaStorage) storage);
        fx.reset(seeder);
        fx.loadPlaces();
        jdbc.update("DELETE FROM community_shared_trip WHERE id <> ?", SHARED);
    }

    @AfterEach
    void tearDown() {
        fx.reset(seeder);
    }

    // TC-01
    @Test
    void feed_mixesBothKinds_ordered_paged_filtered() throws Exception {
        UUID old = fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
        jdbc.update("UPDATE community_check_in SET created_at = TIMESTAMPTZ '2026-11-01T00:00:00Z' WHERE id = ?", old);
        UUID daNang = fx.posted(TOKEN_USER_A, USER_A, DA_NANG_PLACE, "public");
        UUID friends = fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "followers");
        fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "private");

        // Chuyến mẫu đổi lần cuối 01/12/2026: đứng giữa bài mới và bài cũ.
        feed("for_you", TOKEN_USER_B).andExpect(status().isOk())
                .andExpect(jsonPath("$.pagination.total").value(3))
                .andExpect(jsonPath("$.data[*].kind", contains("check_in", "shared_trip", "check_in")))
                .andExpect(jsonPath("$.data[0].checkIn.id").value(daNang.toString()))
                .andExpect(jsonPath("$.data[0].sharedTrip").isEmpty())
                .andExpect(jsonPath("$.data[0].checkIn.photos", hasSize(1)))
                .andExpect(jsonPath("$.data[1].sharedTrip.id").value(SHARED.toString()))
                .andExpect(jsonPath("$.data[1].checkIn").isEmpty())
                .andExpect(jsonPath("$.data[2].checkIn.id").value(old.toString()));
        for (int offset = 0; offset < 3; offset++) {
            String field = offset == 1 ? "sharedTrip" : "checkIn";
            UUID expected = offset == 0 ? daNang : offset == 1 ? SHARED : old;
            call(HttpMethod.GET, ApiPaths.COMMUNITY_FEED + "?tab=for_you&limit=1&offset=" + offset, TOKEN_USER_B)
                    .andExpect(jsonPath("$.data", hasSize(1)))
                    .andExpect(jsonPath("$.data[0]." + field + ".id").value(expected.toString()))
                    .andExpect(jsonPath("$.pagination.total").value(3));
        }
        call(HttpMethod.GET, ApiPaths.COMMUNITY_FEED + "?tab=for_you&offset=9", TOKEN_USER_B)
                .andExpect(jsonPath("$.data", hasSize(0))).andExpect(jsonPath("$.pagination.total").value(3));
        call(HttpMethod.GET, ApiPaths.COMMUNITY_FEED + "?tab=for_you&destinationId=" + DA_NANG, TOKEN_USER_B)
                .andExpect(jsonPath("$.data[*].checkIn.id", contains(daNang.toString())))
                .andExpect(jsonPath("$.pagination.total").value(1));
        call(HttpMethod.GET, ApiPaths.COMMUNITY_FEED + "?tab=for_you&destinationId=" + HA_NOI, TOKEN_USER_B)
                .andExpect(jsonPath("$.data[*].kind", contains("shared_trip", "check_in")));

        // Sửa bài không đẩy lên đầu.
        fx.edit(TOKEN_USER_A, old, "{\"version\":1,\"story\":\"x\"}").andExpect(status().isOk());
        feed("for_you", TOKEN_USER_B).andExpect(jsonPath("$.data[2].checkIn.id").value(old.toString()));

        feed("following", TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(0)));
        fx.follow(USER_B, USER_A);
        feed("following", TOKEN_USER_B).andExpect(jsonPath("$.pagination.total").value(4))
                .andExpect(jsonPath("$.data[0].checkIn.id").value(friends.toString()));
        // Bài của mình không ở tab following.
        feed("following", TOKEN_USER_A).andExpect(jsonPath("$.data", hasSize(0)));

        call(HttpMethod.PUT, ApiPaths.COMMUNITY_HIDDEN_POST.replace("{postId}", daNang.toString()), TOKEN_USER_B)
                .andExpect(status().isOk());
        feed("for_you", TOKEN_USER_B).andExpect(jsonPath("$.pagination.total").value(2));
        call(HttpMethod.DELETE, ApiPaths.COMMUNITY_HIDDEN_POST.replace("{postId}", daNang.toString()), TOKEN_USER_B)
                .andExpect(status().isOk());
        feed("for_you", TOKEN_USER_B).andExpect(jsonPath("$.pagination.total").value(3));
        call(HttpMethod.PUT, ApiPaths.COMMUNITY_HIDDEN_AUTHOR.replace("{accountId}", USER_A.toString()), TOKEN_USER_B)
                .andExpect(status().isOk());
        feed("for_you", TOKEN_USER_B).andExpect(jsonPath("$.pagination.total").value(0));
        jdbc.update("DELETE FROM community_hidden_author");
        fx.block(USER_A, USER_B);
        feed("for_you", TOKEN_USER_B).andExpect(jsonPath("$.pagination.total").value(0));
    }

    // TC-02
    @Test
    void openById_bothKinds() throws Exception {
        UUID post = fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
        UUID secret = fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "private");
        open(post, TOKEN_USER_B).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("check_in"))
                .andExpect(jsonPath("$.data.checkIn.id").value(post.toString()))
                .andExpect(jsonPath("$.data.sharedTrip").isEmpty());
        open(SHARED, TOKEN_USER_B).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("shared_trip"))
                .andExpect(jsonPath("$.data.sharedTrip.id").value(SHARED.toString()))
                .andExpect(jsonPath("$.data.checkIn").isEmpty());
        open(secret, TOKEN_USER_A).andExpect(status().isOk());
        notFound(open(secret, TOKEN_USER_B));
        notFound(open(UUID.randomUUID(), TOKEN_USER_B));
        notFound(open("x", TOKEN_USER_B));
    }

    // TC-03
    @Test
    void likeCommentReply_countsOnCheckIn() throws Exception {
        UUID post = fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
        like(post, TOKEN_USER_B).andExpect(status().isOk()).andExpect(jsonPath("$.data.likeCount").value(1));
        like(post, TOKEN_USER_B).andExpect(jsonPath("$.data.likeCount").value(1));
        UUID root = id(comment(post, TOKEN_USER_B, "Đẹp quá", null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.postId").value(post.toString())));
        UUID reply = id(comment(post, TOKEN_USER_A, "Cảm ơn", root).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.parentCommentId").value(root.toString())));
        call(HttpMethod.PUT, commentPath(post, root) + "/like", TOKEN_USER_A)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.likeCount").value(1));
        call(HttpMethod.GET, comments(post), TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].likeCount").value(1))
                .andExpect(jsonPath("$.data[0].replies[0].id").value(reply.toString()));
        open(post, TOKEN_USER_B).andExpect(jsonPath("$.data.checkIn.likeCount").value(1))
                .andExpect(jsonPath("$.data.checkIn.isLiked").value(true))
                .andExpect(jsonPath("$.data.checkIn.commentCount").value(2));
        // Bình luận của bài này không gắn được vào bài khác.
        comment(SHARED, TOKEN_USER_B, "x", root).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_COMMENT_PARENT_INVALID"));

        call(HttpMethod.DELETE, commentPath(post, root), TOKEN_USER_B).andExpect(status().isOk());
        call(HttpMethod.DELETE, likePath(post), TOKEN_USER_B).andExpect(jsonPath("$.data.likeCount").value(0));
        open(post, TOKEN_USER_B).andExpect(jsonPath("$.data.checkIn.commentCount").value(0))
                .andExpect(jsonPath("$.data.checkIn.isLiked").value(false));
    }

    // TC-04
    @Test
    void noAccess_404Everywhere() throws Exception {
        UUID post = fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "followers");
        everything404(post);
        fx.follow(USER_B, USER_A);
        like(post, TOKEN_USER_B).andExpect(status().isOk());
        jdbc.update("DELETE FROM community_follow");
        everything404(post);
        // Lượt thích còn trong dữ liệu; theo dõi lại thì hiện lại.
        fx.follow(USER_B, USER_A);
        open(post, TOKEN_USER_B).andExpect(jsonPath("$.data.checkIn.isLiked").value(true));
        fx.edit(TOKEN_USER_A, post, "{\"version\":1,\"visibility\":\"private\"}").andExpect(status().isOk());
        everything404(post);
        fx.edit(TOKEN_USER_A, post, "{\"version\":2,\"visibility\":\"public\"}").andExpect(status().isOk());
        fx.block(USER_B, USER_A);
        everything404(post);
    }

    // TC-05
    @Test
    void save_list_unsave() throws Exception {
        UUID post = fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
        save(post, TOKEN_USER_B).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("check_in"))
                .andExpect(jsonPath("$.data.checkIn.id").value(post.toString()))
                .andExpect(jsonPath("$.data.checkIn.isSaved").value(true))
                .andExpect(jsonPath("$.data.checkIn.saveCount").value(1))
                .andExpect(jsonPath("$.data.note").isEmpty())
                .andExpect(jsonPath("$.data.place").isEmpty())
                .andExpect(jsonPath("$.data.sharedTrip").isEmpty());
        jdbc.update("UPDATE community_saved_check_in SET saved_at = TIMESTAMPTZ '2026-12-01T01:00:00Z'");
        save(post, TOKEN_USER_B).andExpect(jsonPath("$.data.savedAt").value("2026-12-01T01:00:00Z"));
        saved(TOKEN_USER_B).andExpect(status().isOk()).andExpect(jsonPath("$.pagination.total").value(1))
                .andExpect(jsonPath("$.data[0].kind").value("check_in"))
                .andExpect(jsonPath("$.data[0].checkIn.id").value(post.toString()));

        save(post, TOKEN_USER_A).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_SAVE_OWN_POST"));
        // Chuyến được chia sẻ lưu ở đường khác.
        notFound(save(SHARED, TOKEN_USER_B));

        fx.edit(TOKEN_USER_A, post, "{\"version\":1,\"visibility\":\"private\"}").andExpect(status().isOk());
        saved(TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.pagination.total").value(0));
        fx.edit(TOKEN_USER_A, post, "{\"version\":2,\"visibility\":\"public\"}").andExpect(status().isOk());
        saved(TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(1)));
        call(HttpMethod.DELETE, savePath(post), TOKEN_USER_B).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isSaved").value(false));
        saved(TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(0)));
    }

    // TC-06
    @Test
    void report_postAndComment() throws Exception {
        UUID post = fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
        UUID c = id(comment(post, TOKEN_USER_A, "Bình luận", null));
        report("post", post).andExpect(status().isCreated());
        report("comment", c).andExpect(status().isCreated());
        // Đã báo cáo thì không còn thấy bình luận đó.
        call(HttpMethod.GET, comments(post), TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(0)));
        UUID secret = fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "private");
        UUID hidden = id(comment(secret, TOKEN_USER_A, "Riêng", null));
        report("post", secret).andExpect(status().isNotFound());
        report("comment", hidden).andExpect(status().isNotFound());
    }

    // TC-07
    @Test
    void notifications_wordingAndUnavailableAfterDelete() throws Exception {
        UUID post = fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
        like(post, TOKEN_USER_B).andExpect(status().isOk());
        comment(post, TOKEN_USER_B, "Hay", null).andExpect(status().isCreated());
        jdbc.update("UPDATE notification SET created_at = created_at - interval '1 minute' "
                + "WHERE type = 'feed.like.received'");
        inbox().andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].type").value("feed.comment.received"))
                .andExpect(jsonPath("$.data[0].body").value("đã bình luận về bài check-in của bạn"))
                .andExpect(jsonPath("$.data[0].target.available").value(true))
                .andExpect(jsonPath("$.data[0].target.postId").value(post.toString()))
                .andExpect(jsonPath("$.data[1].body").value("đã thích bài check-in của bạn"));
        call(HttpMethod.DELETE, ApiPaths.COMMUNITY_POST.replace("{postId}", post.toString()), TOKEN_USER_A)
                .andExpect(status().isOk());
        inbox().andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].target.available").value(false))
                .andExpect(jsonPath("$.data[1].body").value("đã thích bài check-in của bạn"));
    }

    // TC-08
    @Test
    void delete_cascades() throws Exception {
        UUID post = fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
        like(post, TOKEN_USER_B).andExpect(status().isOk());
        UUID c = id(comment(post, TOKEN_USER_B, "Hay", null));
        call(HttpMethod.PUT, commentPath(post, c) + "/like", TOKEN_USER_A).andExpect(status().isOk());
        save(post, TOKEN_USER_B).andExpect(status().isOk());
        call(HttpMethod.PUT, ApiPaths.COMMUNITY_HIDDEN_POST.replace("{postId}", post.toString()), TOKEN_USER_B)
                .andExpect(status().isOk());
        int sampleComments = fx.count("SELECT count(*) FROM community_comment WHERE shared_trip_id = ?", SHARED);
        call(HttpMethod.DELETE, ApiPaths.COMMUNITY_POST.replace("{postId}", post.toString()), TOKEN_USER_A)
                .andExpect(status().isOk());
        assertThat(fx.count("SELECT count(*) FROM community_post_like")).isZero();
        assertThat(fx.count("SELECT count(*) FROM community_comment")).isEqualTo(sampleComments);
        assertThat(fx.count("SELECT count(*) FROM community_comment_like")).isZero();
        assertThat(fx.count("SELECT count(*) FROM community_saved_check_in")).isZero();
        assertThat(fx.count("SELECT count(*) FROM community_hidden_post")).isZero();
        assertThat(fx.count("SELECT count(*) FROM community_check_in_photo")).isZero();
    }

    /** Thích và xoá bài cùng lúc: không lỗi máy chủ, không còn lượt thích của bài đã mất. */
    @Test
    void likeWhileDeleting_noServerError() throws Exception {
        CommunityHideIT.register(mvc, TOKEN_GOOGLE_NEW);
        for (int round = 0; round < 5; round++) {
            UUID post = fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
            var codes = CheckInWriteIT.together(
                    () -> like(post, TOKEN_GOOGLE_NEW).andReturn().getResponse().getStatus(),
                    () -> call(HttpMethod.DELETE, ApiPaths.COMMUNITY_POST.replace("{postId}", post.toString()),
                            TOKEN_USER_A).andReturn().getResponse().getStatus());
            assertThat(codes.get(0)).isIn(200, 404);
            assertThat(codes.get(1)).isEqualTo(200);
            assertThat(fx.count("SELECT count(*) FROM community_post_like")).isZero();
        }
    }

    // TC-09
    @Test
    void profileLikeCount_bothKinds_publicOnly() throws Exception {
        UUID pub = fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
        UUID friends = fx.posted(TOKEN_USER_A, USER_A, ATTRACTION, "followers");
        fx.follow(USER_B, USER_A);
        like(pub, TOKEN_USER_B).andExpect(status().isOk());
        like(friends, TOKEN_USER_B).andExpect(status().isOk());
        like(SHARED, TOKEN_USER_B).andExpect(status().isOk());
        call(HttpMethod.GET, ApiPaths.COMMUNITY_ME_PROFILE, TOKEN_USER_A)
                .andExpect(jsonPath("$.data.likeCount").value(2));
    }

    private void everything404(UUID post) throws Exception {
        notFound(open(post, TOKEN_USER_B));
        notFound(like(post, TOKEN_USER_B));
        notFound(call(HttpMethod.DELETE, likePath(post), TOKEN_USER_B));
        notFound(comment(post, TOKEN_USER_B, "x", null));
        notFound(call(HttpMethod.GET, comments(post), TOKEN_USER_B));
        notFound(save(post, TOKEN_USER_B));
        notFound(call(HttpMethod.DELETE, savePath(post), TOKEN_USER_B));
        notFound(call(HttpMethod.PUT, ApiPaths.COMMUNITY_HIDDEN_POST.replace("{postId}", post.toString()),
                TOKEN_USER_B));
        report("post", post).andExpect(status().isNotFound());
    }

    private static void notFound(ResultActions r) throws Exception {
        r.andExpect(status().isNotFound()).andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
    }

    private ResultActions feed(String tab, String token) throws Exception {
        return call(HttpMethod.GET, ApiPaths.COMMUNITY_FEED + "?tab=" + tab, token);
    }

    private ResultActions open(Object post, String token) throws Exception {
        return call(HttpMethod.GET, ApiPaths.COMMUNITY_POST.replace("{postId}", post.toString()), token);
    }

    private ResultActions like(UUID post, String token) throws Exception {
        return call(HttpMethod.PUT, likePath(post), token);
    }

    private ResultActions save(UUID post, String token) throws Exception {
        return call(HttpMethod.PUT, savePath(post), token);
    }

    private ResultActions saved(String token) throws Exception {
        return call(HttpMethod.GET, ApiPaths.COMMUNITY_ME_SAVED + "?kind=check_in", token);
    }

    private ResultActions inbox() throws Exception {
        return call(HttpMethod.GET, ApiPaths.NOTIFICATION_NOTIFICATIONS, TOKEN_USER_A);
    }

    private ResultActions comment(UUID post, String token, String content, UUID replyTo) throws Exception {
        return json(MockMvcRequestBuilders.post(comments(post)), token, "{\"content\":\"" + content + "\""
                + (replyTo == null ? "" : ",\"replyToCommentId\":\"" + replyTo + "\"") + "}");
    }

    private ResultActions report(String type, UUID target) throws Exception {
        return json(MockMvcRequestBuilders.post(ApiPaths.COMMUNITY_REPORTS), TOKEN_USER_B,
                "{\"targetType\":\"" + type + "\",\"targetId\":\"" + target + "\",\"reason\":\"spam\"}");
    }

    private ResultActions json(MockHttpServletRequestBuilder b, String token, String body) throws Exception {
        return mvc.perform(authed(b, token).header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions call(HttpMethod method, String url, String token) throws Exception {
        return mvc.perform(authed(MockMvcRequestBuilders.request(method, url), token));
    }

    private static String likePath(UUID post) {
        return ApiPaths.COMMUNITY_POST_LIKE.replace("{postId}", post.toString());
    }

    private static String savePath(UUID post) {
        return ApiPaths.COMMUNITY_SAVED_CHECK_IN.replace("{postId}", post.toString());
    }

    private static String comments(UUID post) {
        return ApiPaths.COMMUNITY_POST_COMMENTS.replace("{postId}", post.toString());
    }

    private static String commentPath(UUID post, UUID comment) {
        return comments(post) + "/" + comment;
    }
}
