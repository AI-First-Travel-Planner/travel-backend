package com.aitravelplanner.notification;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.notification.application.NotificationCleanupJob;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-068 · {@code notification-api.md} v0.1 §1.3, §2.1–2.4, §2.6, §3.1–3.4, §3.7. A = {@code mock:user-a} (chủ bài
 * {@code public} {@code …c0001}, chưa có tên), B = {@code mock:user-b} ("Mock User 2"), C = {@code mock:google-new}
 * ("Google New").
 */
@WebLayerTest
class NotificationIT {

    static final UUID USER_A = CommunityMockSeeder.MOCK_USER_A_ID;
    static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    static final UUID SHARED_1 = CommunityMockSeeder.SHARED_TRIP_1;
    static final String DA_NANG = "01900000-0000-7000-8000-000000000002";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    NotificationCleanupJob cleanup;

    @BeforeEach
    void setUp() {
        reset();
    }

    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM notification");
        jdbc.update("DELETE FROM notification_device");
        jdbc.update("DELETE FROM notification_settings");
        jdbc.update("DELETE FROM community_post_like");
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
        // Mẫu §5 có sẵn B theo dõi A; bỏ để mỗi ca tự tạo sự kiện theo dõi.
        jdbc.update("DELETE FROM community_follow");
    }

    // TC-01: theo dõi ⇒ hộp người được theo dõi; công tắc community mặc định tắt vẫn ghi hộp (CQ-NT-01)
    @Test
    void follow_recordsInbox_evenWithCommunitySwitchOff() throws Exception {
        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());

        inbox(TOKEN_USER_A, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].type").value("profile.follower.new"))
                .andExpect(jsonPath("$.data[0].title").value("Mock User 2"))
                .andExpect(jsonPath("$.data[0].body").value("đã theo dõi bạn"))
                .andExpect(jsonPath("$.data[0].actor.accountId").value(USER_B.toString()))
                .andExpect(jsonPath("$.data[0].actor.displayName").value("Mock User 2"))
                .andExpect(jsonPath("$.data[0].groupedCount").value(1))
                .andExpect(jsonPath("$.data[0].target.kind").value("profile"))
                .andExpect(jsonPath("$.data[0].target.available").value(true))
                .andExpect(jsonPath("$.data[0].target.accountId").value(USER_B.toString()))
                .andExpect(jsonPath("$.data[0].target.postId").value(nullValue()))
                .andExpect(jsonPath("$.data[0].target.tripId").value(nullValue()))
                .andExpect(jsonPath("$.data[0].readAt").value(nullValue()))
                .andExpect(jsonPath("$.pagination.total").value(1));
        unread(TOKEN_USER_A).andExpect(jsonPath("$.data.unreadCount").value(1));
        // Người theo dõi không nhận gì
        unread(TOKEN_USER_B).andExpect(jsonPath("$.data.unreadCount").value(0));
    }

    // TC-02: chống lặp 24 giờ; theo dõi lại khi đang theo dõi không tạo thêm
    @Test
    void followUnfollowFollow_oneNotification() throws Exception {
        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());
        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());
        mvc.perform(authed(delete(followPath(USER_A)), TOKEN_USER_B)).andExpect(status().isOk());
        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());
        assertThat(rows()).isEqualTo(1);

        // Quá 24 giờ ⇒ thông báo mới
        jdbc.update("UPDATE notification_actor SET acted_at = acted_at - INTERVAL '25 hours'");
        mvc.perform(authed(delete(followPath(USER_A)), TOKEN_USER_B)).andExpect(status().isOk());
        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());
        assertThat(rows()).isEqualTo(2);
    }

    // TC-03: gộp lượt thích; thích bài của chính mình không tạo; thích, bỏ, thích lại ⇒ không thêm
    @Test
    void likes_groupedPerPost() throws Exception {
        UUID c = register(TOKEN_GOOGLE_NEW);
        like(SHARED_1, TOKEN_USER_A).andExpect(status().isOk());
        assertThat(rows()).isZero();

        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        mvc.perform(authed(delete(likePath(SHARED_1)), TOKEN_USER_B)).andExpect(status().isOk());
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        like(SHARED_1, TOKEN_GOOGLE_NEW).andExpect(status().isOk());

        assertThat(rows()).isEqualTo(1);
        inbox(TOKEN_USER_A, "")
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].type").value("feed.like.received"))
                .andExpect(jsonPath("$.data[0].groupedCount").value(2))
                .andExpect(jsonPath("$.data[0].actor.accountId").value(c.toString()))
                .andExpect(jsonPath("$.data[0].title").value("Google New và 1 người khác"))
                .andExpect(jsonPath("$.data[0].body").value("đã thích chuyến bạn chia sẻ"))
                .andExpect(jsonPath("$.data[0].target.kind").value("post"))
                .andExpect(jsonPath("$.data[0].target.postId").value(SHARED_1.toString()))
                .andExpect(jsonPath("$.data[0].target.available").value(true));
        unread(TOKEN_USER_A).andExpect(jsonPath("$.data.unreadCount").value(1));

        // Bài bỏ chia sẻ ⇒ thông báo vẫn hiện, đích không còn
        jdbc.update("DELETE FROM community_shared_trip WHERE id = ?", SHARED_1);
        inbox(TOKEN_USER_A, "").andExpect(jsonPath("$.data[0].target.available").value(false));
    }

    // TC-04: hết 5 phút hoặc đã đọc ⇒ không gộp nữa
    @Test
    void likes_newGroupAfterWindowOrRead() throws Exception {
        UUID c = register(TOKEN_GOOGLE_NEW);
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        jdbc.update("UPDATE notification SET created_at = created_at - INTERVAL '6 minutes'");
        like(SHARED_1, TOKEN_GOOGLE_NEW).andExpect(status().isOk());
        assertThat(rows()).isEqualTo(2);

        jdbc.update("DELETE FROM notification");
        jdbc.update("DELETE FROM community_post_like");
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        String id = firstId(TOKEN_USER_A);
        read(id, TOKEN_USER_A).andExpect(status().isOk());
        like(SHARED_1, TOKEN_GOOGLE_NEW).andExpect(status().isOk());
        assertThat(rows()).isEqualTo(2);
        inbox(TOKEN_USER_A, "?unreadOnly=true")
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].actor.accountId").value(c.toString()))
                .andExpect(jsonPath("$.data[0].groupedCount").value(1))
                .andExpect(jsonPath("$.data[0].title").value("Google New"));
    }

    // TC-05: bình luận, trả lời; một bình luận một thông báo mỗi người nhận
    @Test
    void commentsAndReplies() throws Exception {
        register(TOKEN_GOOGLE_NEW);
        String rootB = comment(SHARED_1, TOKEN_USER_B, null);
        // A (chủ bài) nhận feed.comment.received
        inbox(TOKEN_USER_A, "")
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].type").value("feed.comment.received"))
                .andExpect(jsonPath("$.data[0].body").value("đã bình luận về chuyến bạn chia sẻ"))
                .andExpect(jsonPath("$.data[0].target.commentId").value(rootB));

        // C trả lời B ⇒ B nhận reply, A nhận comment
        String replyC = comment(SHARED_1, TOKEN_GOOGLE_NEW, rootB);
        inbox(TOKEN_USER_B, "")
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].type").value("feed.reply.received"))
                .andExpect(jsonPath("$.data[0].title").value("Google New"))
                .andExpect(jsonPath("$.data[0].body").value("đã trả lời bình luận của bạn"))
                .andExpect(jsonPath("$.data[0].target.commentId").value(replyC));
        inbox(TOKEN_USER_A, "").andExpect(jsonPath("$.data.length()").value(2));

        // A (chủ bài) trả lời B ⇒ chỉ B nhận reply; A không tự báo
        comment(SHARED_1, TOKEN_USER_A, rootB);
        inbox(TOKEN_USER_B, "").andExpect(jsonPath("$.data.length()").value(2));
        inbox(TOKEN_USER_A, "").andExpect(jsonPath("$.data.length()").value(2));

        // B trả lời bình luận của A (chủ bài) ⇒ A chỉ nhận một reply, không thêm comment
        String rootA = comment(SHARED_1, TOKEN_USER_A, null);
        comment(SHARED_1, TOKEN_USER_B, rootA);
        inbox(TOKEN_USER_A, "")
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].type").value("feed.reply.received"));

        // B trả lời chính mình ⇒ không reply; A nhận comment
        comment(SHARED_1, TOKEN_USER_B, rootB);
        inbox(TOKEN_USER_B, "").andExpect(jsonPath("$.data.length()").value(2));
        inbox(TOKEN_USER_A, "")
                .andExpect(jsonPath("$.data.length()").value(4))
                .andExpect(jsonPath("$.data[0].type").value("feed.comment.received"));
    }

    // TC-06: chặn sau khi có ⇒ ẩn, không tính chưa đọc, đọc ⇒ 404; bỏ chặn ⇒ hiện lại
    @Test
    void blockHidesAndUnblockRestores() throws Exception {
        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());
        String id = firstId(TOKEN_USER_A);

        mvc.perform(authed(put(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", USER_B.toString())), TOKEN_USER_A))
                .andExpect(status().isOk());
        inbox(TOKEN_USER_A, "").andExpect(jsonPath("$.data.length()").value(0))
                .andExpect(jsonPath("$.pagination.total").value(0));
        unread(TOKEN_USER_A).andExpect(jsonPath("$.data.unreadCount").value(0));
        read(id, TOKEN_USER_A).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOTIFICATION_NOT_FOUND"));

        mvc.perform(authed(delete(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", USER_B.toString())), TOKEN_USER_A))
                .andExpect(status().isOk());
        unread(TOKEN_USER_A).andExpect(jsonPath("$.data.unreadCount").value(1));
        inbox(TOKEN_USER_A, "").andExpect(jsonPath("$.data[0].id").value(id));
    }

    // TC-07: đọc một, đọc hết, của người khác, sai id
    @Test
    void readOneAndAll() throws Exception {
        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        String id = firstId(TOKEN_USER_A);

        String first = read(id, TOKEN_USER_A)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.notification.id").value(id))
                .andExpect(jsonPath("$.data.unreadCount").value(1))
                .andReturn().getResponse().getContentAsString();
        String readAt = JsonPath.read(first, "$.data.notification.readAt");
        assertThat(readAt).isNotNull();
        read(id, TOKEN_USER_A).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.notification.readAt").value(readAt));

        read(id, TOKEN_USER_B).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOTIFICATION_NOT_FOUND"));
        read(UUID.randomUUID().toString(), TOKEN_USER_A).andExpect(status().isNotFound());
        read("not-a-uuid", TOKEN_USER_A).andExpect(status().isNotFound());

        readAll(TOKEN_USER_A).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.markedCount").value(1))
                .andExpect(jsonPath("$.data.unreadCount").value(0));
        readAll(TOKEN_USER_A).andExpect(jsonPath("$.data.markedCount").value(0));
        inbox(TOKEN_USER_A, "?unreadOnly=true").andExpect(jsonPath("$.data.length()").value(0));
    }

    // TC-08: phân trang, ngoài khoảng ⇒ 422
    @Test
    void paging() throws Exception {
        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        inbox(TOKEN_USER_A, "?limit=1&offset=1")
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].type").value("profile.follower.new"))
                .andExpect(jsonPath("$.pagination.limit").value(1))
                .andExpect(jsonPath("$.pagination.offset").value(1))
                .andExpect(jsonPath("$.pagination.total").value(2));
        inbox(TOKEN_USER_A, "?limit=51").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        inbox(TOKEN_USER_A, "?offset=-1").andExpect(status().isUnprocessableEntity());
    }

    // TC-09: giữ 90 ngày, tối đa 200
    @Test
    void retention() throws Exception {
        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());
        jdbc.update("UPDATE notification SET created_at = now() - INTERVAL '91 days'");
        inbox(TOKEN_USER_A, "").andExpect(jsonPath("$.data.length()").value(0));
        unread(TOKEN_USER_A).andExpect(jsonPath("$.data.unreadCount").value(0));
        assertThat(cleanup.deleteExpired()).isEqualTo(1);
        assertThat(rows()).isZero();

        for (int i = 0; i < 200; i++) {
            jdbc.update("INSERT INTO notification (id, recipient_id, type, target_kind, trip_id, job_id, option_count, "
                    + "created_at) VALUES (?, ?, 'plan.job.completed', 'plan_options', ?, ?, 1, "
                    + "now() - make_interval(mins => ?))", UUID.randomUUID(), USER_A, UUID.randomUUID(),
                    UUID.randomUUID(), i + 10);
        }
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        assertThat(rows()).isEqualTo(200);
        inbox(TOKEN_USER_A, "?limit=1").andExpect(jsonPath("$.data[0].type").value("feed.like.received"))
                .andExpect(jsonPath("$.pagination.total").value(200));
    }

    // TC-10: xoá tài khoản C ⇒ bớt C khỏi nhóm gộp; thông báo chỉ có C ⇒ xoá; hộp của C xoá
    @Test
    void accountDeletion() throws Exception {
        UUID c = register(TOKEN_GOOGLE_NEW);
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        like(SHARED_1, TOKEN_GOOGLE_NEW).andExpect(status().isOk());
        follow(USER_A, TOKEN_GOOGLE_NEW).andExpect(status().isOk());
        follow(c, TOKEN_USER_B).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM notification WHERE recipient_id = ?", USER_A)).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM notification WHERE recipient_id = ?", c)).isEqualTo(1);

        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM notification WHERE recipient_id = ?", c)).isZero();
        assertThat(count("SELECT count(*) FROM notification WHERE recipient_id = ?", USER_A)).isEqualTo(1);
        inbox(TOKEN_USER_A, "")
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].type").value("feed.like.received"))
                .andExpect(jsonPath("$.data[0].groupedCount").value(1))
                .andExpect(jsonPath("$.data[0].actor.accountId").value(USER_B.toString()))
                .andExpect(jsonPath("$.data[0].title").value("Mock User 2"));
    }

    // TC-11: công tắc
    @Test
    void settings() throws Exception {
        mvc.perform(authed(get(ApiPaths.NOTIFICATION_SETTINGS), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tripChanges").value(true))
                .andExpect(jsonPath("$.data.community").value(false));
        patchSettings(TOKEN_USER_A, "{\"community\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tripChanges").value(true))
                .andExpect(jsonPath("$.data.community").value(true));
        patchSettings(TOKEN_USER_A, "{\"tripChanges\":false}")
                .andExpect(jsonPath("$.data.tripChanges").value(false))
                .andExpect(jsonPath("$.data.community").value(true));
        mvc.perform(authed(get(ApiPaths.NOTIFICATION_SETTINGS), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.tripChanges").value(false));
        // Người khác vẫn mặc định
        mvc.perform(authed(get(ApiPaths.NOTIFICATION_SETTINGS), TOKEN_USER_B))
                .andExpect(jsonPath("$.data.tripChanges").value(true));

        patchSettings(TOKEN_USER_A, "{\"community\":null}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("community"));
        patchSettings(TOKEN_USER_A, "{\"messages\":true}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("messages"));
        patchSettings(TOKEN_USER_A, "{\"community\":\"yes\"}").andExpect(status().isUnprocessableEntity());
        mvc.perform(authed(get(ApiPaths.NOTIFICATION_SETTINGS), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.community").value(true));

        // Tắt community vẫn ghi hộp (CQ-NT-01)
        patchSettings(TOKEN_USER_A, "{\"community\":false}").andExpect(status().isOk());
        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());
        unread(TOKEN_USER_A).andExpect(jsonPath("$.data.unreadCount").value(1));
    }

    // TASK-203 TC-1, TC-2: công tắc Tin nhắn mặc định tắt, đổi riêng từng field
    @Test
    void messagesSwitch() throws Exception {
        mvc.perform(authed(get(ApiPaths.NOTIFICATION_SETTINGS), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.messages").value(false));
        // Dòng lưu từ trước khi có cột
        jdbc.update("INSERT INTO notification_settings (account_id, trip_changes, community, updated_at) "
                + "VALUES (?, false, true, now())", USER_A);
        mvc.perform(authed(get(ApiPaths.NOTIFICATION_SETTINGS), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.messages").value(false));
        patchSettings(TOKEN_USER_A, "{\"messages\":true}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages").value(true))
                .andExpect(jsonPath("$.data.tripChanges").value(false))
                .andExpect(jsonPath("$.data.community").value(true));
        patchSettings(TOKEN_USER_A, "{\"community\":false}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages").value(true))
                .andExpect(jsonPath("$.data.tripChanges").value(false));
        for (String bad : new String[]{"null", "1", "\"true\""}) {
            patchSettings(TOKEN_USER_A, "{\"messages\":" + bad + "}").andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("messages"));
        }
        mvc.perform(authed(get(ApiPaths.NOTIFICATION_SETTINGS), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.messages").value(true));
        mvc.perform(authed(get(ApiPaths.NOTIFICATION_SETTINGS), TOKEN_USER_B))
                .andExpect(jsonPath("$.data.messages").value(false));
    }

    // TC-12: lượt tạo phương án succeeded ⇒ plan.job.completed; chọn phương án ⇒ đích không còn
    @Test
    void planJobCompleted() throws Exception {
        String tripId = createTrip(TOKEN_USER_A);
        String jobId = JsonPath.read(mvc.perform(authed(post(ApiPaths.PLANNER_TRIP_PLAN_JOBS, tripId), TOKEN_USER_A)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString(), "$.data.id");
        awaitSucceeded(jobId);
        int options = jdbc.queryForObject("SELECT option_count FROM plan_job WHERE id = ?", Integer.class,
                UUID.fromString(jobId));

        awaitRows(1);
        inbox(TOKEN_USER_A, "")
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].type").value("plan.job.completed"))
                .andExpect(jsonPath("$.data[0].title").value("Đã có " + options + " phương án"))
                .andExpect(jsonPath("$.data[0].body").value("Chuyến Đà Nẵng, chọn một để lưu"))
                .andExpect(jsonPath("$.data[0].actor").value(nullValue()))
                .andExpect(jsonPath("$.data[0].groupedCount").value(1))
                .andExpect(jsonPath("$.data[0].target.kind").value("plan_options"))
                .andExpect(jsonPath("$.data[0].target.tripId").value(tripId))
                .andExpect(jsonPath("$.data[0].target.jobId").value(jobId))
                .andExpect(jsonPath("$.data[0].target.available").value(true));

        jdbc.update("DELETE FROM plan_option WHERE job_id = ?", UUID.fromString(jobId));
        inbox(TOKEN_USER_A, "").andExpect(jsonPath("$.data[0].target.available").value(false));
        // Không lộ sang người khác
        unread(TOKEN_USER_B).andExpect(jsonPath("$.data.unreadCount").value(0));
    }

    // TC-13: chưa đăng ký ⇒ 403
    @Test
    void notRegistered_403() throws Exception {
        mvc.perform(authed(get(ApiPaths.NOTIFICATION_UNREAD_COUNT), TOKEN_GOOGLE_NEW))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
    }

    // --- helpers ---

    static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String token) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private ResultActions inbox(String token, String query) throws Exception {
        return mvc.perform(authed(get(ApiPaths.NOTIFICATION_NOTIFICATIONS + query), token));
    }

    private ResultActions unread(String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.NOTIFICATION_UNREAD_COUNT), token));
    }

    private ResultActions read(String id, String token) throws Exception {
        return mvc.perform(authed(post(ApiPaths.NOTIFICATION_READ.replace("{notificationId}", id)), token));
    }

    private ResultActions readAll(String token) throws Exception {
        return mvc.perform(authed(post(ApiPaths.NOTIFICATION_READ_ALL), token));
    }

    private ResultActions patchSettings(String token, String body) throws Exception {
        return mvc.perform(authed(patch(ApiPaths.NOTIFICATION_SETTINGS), token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String firstId(String token) throws Exception {
        return JsonPath.read(inbox(token, "").andReturn().getResponse().getContentAsString(), "$.data[0].id");
    }

    private static String followPath(UUID target) {
        return ApiPaths.COMMUNITY_PROFILE_FOLLOW.replace("{accountId}", target.toString());
    }

    private static String likePath(UUID post) {
        return ApiPaths.COMMUNITY_POST_LIKE.replace("{postId}", post.toString());
    }

    private ResultActions follow(UUID target, String token) throws Exception {
        return mvc.perform(authed(put(followPath(target)), token));
    }

    private ResultActions like(UUID post, String token) throws Exception {
        return mvc.perform(authed(put(likePath(post)), token));
    }

    private String comment(UUID post, String token, String replyTo) throws Exception {
        String body = replyTo == null ? "{\"content\":\"Hay quá\"}"
                : "{\"content\":\"Đồng ý\",\"replyToCommentId\":\"" + replyTo + "\"}";
        String res = mvc.perform(authed(post(ApiPaths.COMMUNITY_POST_COMMENTS.replace("{postId}", post.toString())),
                                token)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(res, "$.data.id");
    }

    private UUID register(String token) throws Exception {
        String res = mvc.perform(authed(post(ApiPaths.ACCOUNT_ME), token)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(res, "$.data.id"));
    }

    private String createTrip(String token) throws Exception {
        LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
        String json = "{\"destinationIds\":[\"" + DA_NANG + "\"],\"startDate\":\"" + start + "\",\"endDate\":\""
                + start.plusDays(1) + "\",\"budgetVnd\":9000000,\"travelerCount\":2}";
        String res = mvc.perform(authed(post(ApiPaths.TRIP_TRIPS), token)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(res, "$.data.id");
    }

    private void awaitSucceeded(String jobId) throws Exception {
        long deadline = System.currentTimeMillis() + 20_000;
        while (true) {
            String body = mvc.perform(authed(get(ApiPaths.PLANNER_PLAN_JOB_BY_ID, jobId), TOKEN_USER_A))
                    .andReturn().getResponse().getContentAsString();
            String status = JsonPath.read(body, "$.data.status");
            if (status.equals("succeeded")) {
                return;
            }
            if (!status.equals("queued") && !status.equals("running") || System.currentTimeMillis() > deadline) {
                throw new AssertionError("job not succeeded: " + body);
            }
            Thread.sleep(100);
        }
    }

    /** Thông báo của job ghi sau khi giao dịch lưu phương án commit, trên thread của job. */
    private void awaitRows(int n) throws Exception {
        long deadline = System.currentTimeMillis() + 5_000;
        while (rows() < n && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
    }

    private int rows() {
        return count("SELECT count(*) FROM notification");
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
