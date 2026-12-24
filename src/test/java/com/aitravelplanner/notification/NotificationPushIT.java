package com.aitravelplanner.notification;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.push.MockPushSender;
import com.aitravelplanner.integrations.push.PushMessage;
import com.aitravelplanner.integrations.push.PushSender;
import com.aitravelplanner.notification.application.NotificationCleanupJob;
import com.aitravelplanner.notification.application.PushDispatcher;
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

import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-069 · {@code notification-api.md} v0.1 §1.3 (tần suất, gộp), §2.5, §3.6, §3.7, §5; ADR-E12 mục 2–7. A =
 * {@code mock:user-a} (chủ bài {@code …c0001}), B = {@code mock:user-b}, C = {@code mock:google-new}.
 */
@WebLayerTest
class NotificationPushIT {

    static final UUID USER_A = CommunityMockSeeder.MOCK_USER_A_ID;
    static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    static final UUID SHARED_1 = CommunityMockSeeder.SHARED_TRIP_1;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    PushDispatcher dispatcher;

    @Autowired
    PushSender pushSender;

    @Autowired
    NotificationCleanupJob cleanup;

    /** Bộ gửi so hạn bằng đồng hồ này, không bằng {@code now()} của CSDL; giờ trong Docker có thể lệch máy (BUG-011). */
    @Autowired
    Clock clock;

    /** Mốc theo đồng hồ của bộ gửi, lệch {@code seconds} giây. */
    Timestamp dispatcherNow(long seconds) {
        return Timestamp.from(clock.instant().plusSeconds(seconds));
    }

    MockPushSender mock;

    @BeforeEach
    void setUp() {
        mock = (MockPushSender) pushSender;
        reset();
    }

    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM push_outbox");
        jdbc.update("DELETE FROM notification_device");
        jdbc.update("DELETE FROM notification");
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
        jdbc.update("DELETE FROM community_follow");
        mock.clear();
    }

    // TC-01: đăng ký máy; không trả token; body sai ⇒ 422 tại từng field
    @Test
    void registerDevice() throws Exception {
        UUID device = UUID.randomUUID();
        putDevice(device, TOKEN_USER_A, "tok-a", "granted")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deviceId").value(device.toString()))
                .andExpect(jsonPath("$.data.permission").value("granted"))
                .andExpect(jsonPath("$.data.updatedAt").exists())
                .andExpect(jsonPath("$.data.fcmToken").doesNotExist());
        assertThat(count("SELECT count(*) FROM notification_device WHERE account_id = ?", USER_A)).isEqualTo(1);

        // Gọi lại đổi quyền
        putDevice(device, TOKEN_USER_A, "tok-a", "denied").andExpect(jsonPath("$.data.permission").value("denied"));
        assertThat(count("SELECT count(*) FROM notification_device")).isEqualTo(1);

        mvc.perform(authed(put(devicePath("not-a-uuid")), TOKEN_USER_A).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fcmToken\":\"\",\"permission\":\"maybe\",\"platform\":\"ios\",\"appVersion\":\"1.0\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.fieldErrors[*].field")
                        .value(hasItems("deviceId", "fcmToken", "permission", "platform", "appVersion")));
        mvc.perform(authed(put(devicePath(device.toString())), TOKEN_USER_A).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fcmToken\":\"" + "x".repeat(4097) + "\",\"permission\":\"granted\","
                                + "\"platform\":\"android\",\"appVersion\":\"1.0.0\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("fcmToken"));
        // Token dài 4096 ký tự vẫn lưu được
        putDevice(UUID.randomUUID(), TOKEN_USER_A, "y".repeat(4096), "granted").andExpect(status().isOk());
    }

    // TC-02: gỡ máy hai lần; máy của người khác ⇒ 404
    @Test
    void unregisterDevice() throws Exception {
        UUID device = UUID.randomUUID();
        putDevice(device, TOKEN_USER_A, "tok-a", "granted").andExpect(status().isOk());
        mvc.perform(authed(delete(devicePath(device.toString())), TOKEN_USER_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOTIFICATION_DEVICE_NOT_FOUND"));
        mvc.perform(authed(delete(devicePath(device.toString())), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deviceId").value(device.toString()))
                .andExpect(jsonPath("$.data.deleted").value(true));
        mvc.perform(authed(delete(devicePath(device.toString())), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOTIFICATION_DEVICE_NOT_FOUND"));
    }

    // TC-03: công tắc community mặc định tắt ⇒ chỉ ghi hộp; bật ⇒ đẩy câu cố định, data type + notificationId
    @Test
    void pushFollowsSwitch() throws Exception {
        putDevice(UUID.randomUUID(), TOKEN_USER_A, "tok-a", "granted").andExpect(status().isOk());
        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM notification")).isEqualTo(1);
        assertThat(outbox()).isZero();

        settings(TOKEN_USER_A, "{\"community\":true}");
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        assertThat(outbox()).isEqualTo(1);

        // Đang có người giữ (hạn giữ chưa hết) ⇒ không nhận; hết hạn ⇒ nhận lại
        jdbc.update("UPDATE push_outbox SET lease_until = ?", dispatcherNow(30));
        assertThat(dispatcher.dispatch()).isZero();
        jdbc.update("UPDATE push_outbox SET lease_until = ?", dispatcherNow(-1));
        assertThat(dispatcher.dispatch()).isEqualTo(1);
        assertThat(outbox()).isZero();
        List<PushMessage> sent = mock.sent();
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).token()).isEqualTo("tok-a");
        assertThat(sent.get(0).text()).isEqualTo("Có người thích chuyến bạn chia sẻ");
        assertThat(sent.get(0).type()).isEqualTo("feed.like.received");
        UUID likeId = jdbc.queryForObject("SELECT id FROM notification WHERE type = 'feed.like.received'", UUID.class);
        assertThat(sent.get(0).notificationId()).isEqualTo(likeId);
    }

    // TC-04: lượt thích gộp chỉ đẩy lần đầu; máy chưa cấp quyền không nhận; mỗi máy granted một dòng
    @Test
    void groupedLikePushesOnce_onlyGrantedDevices() throws Exception {
        register(TOKEN_GOOGLE_NEW);
        settings(TOKEN_USER_A, "{\"community\":true}");
        putDevice(UUID.randomUUID(), TOKEN_USER_A, "tok-a1", "granted").andExpect(status().isOk());
        putDevice(UUID.randomUUID(), TOKEN_USER_A, "tok-a2", "granted").andExpect(status().isOk());
        putDevice(UUID.randomUUID(), TOKEN_USER_A, "tok-a3", "denied").andExpect(status().isOk());
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        like(SHARED_1, TOKEN_GOOGLE_NEW).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM notification")).isEqualTo(1);
        assertThat(outbox()).isEqualTo(2);
        dispatcher.dispatch();
        assertThat(mock.sent()).extracting(PushMessage::token).containsExactlyInAnyOrder("tok-a1", "tok-a2");
    }

    // TC-05: token chết ⇒ gỡ máy, hộp vẫn có thông báo (§5)
    @Test
    void deadTokenRemovesDevice() throws Exception {
        settings(TOKEN_USER_A, "{\"community\":true}");
        putDevice(UUID.randomUUID(), TOKEN_USER_A, MockPushSender.TOKEN_UNREGISTERED, "granted")
                .andExpect(status().isOk());
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        dispatcher.dispatch();
        assertThat(count("SELECT count(*) FROM notification_device")).isZero();
        assertThat(outbox()).isZero();
        mvc.perform(authed(get(ApiPaths.NOTIFICATION_UNREAD_COUNT), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.unreadCount").value(1));
    }

    // TC-06: lỗi tạm ⇒ thử lại sau 30 giây; quá 1 giờ ⇒ bỏ. Lỗi khác ⇒ bỏ, giữ máy
    @Test
    void retryThenGiveUp() throws Exception {
        settings(TOKEN_USER_A, "{\"community\":true}");
        putDevice(UUID.randomUUID(), TOKEN_USER_A, MockPushSender.TOKEN_UNAVAILABLE, "granted")
                .andExpect(status().isOk());
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        dispatcher.dispatch();
        assertThat(count("SELECT count(*) FROM push_outbox WHERE attempts = 1 AND lease_until IS NULL "
                + "AND next_attempt_at > ?", dispatcherNow(20))).isEqualTo(1);
        // Chưa tới hạn ⇒ không gửi lại
        assertThat(dispatcher.dispatch()).isZero();

        jdbc.update("UPDATE push_outbox SET next_attempt_at = ?, created_at = ?", dispatcherNow(0),
                dispatcherNow(-61 * 60));
        dispatcher.dispatch();
        assertThat(outbox()).isZero();
        assertThat(count("SELECT count(*) FROM notification_device")).isEqualTo(1);

        jdbc.update("DELETE FROM notification_device");
        jdbc.update("DELETE FROM notification");
        putDevice(UUID.randomUUID(), TOKEN_USER_A, MockPushSender.TOKEN_INVALID, "granted").andExpect(status().isOk());
        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());
        dispatcher.dispatch();
        assertThat(outbox()).isZero();
        assertThat(count("SELECT count(*) FROM notification_device")).isEqualTo(1);
    }

    // TC-07: kiểm lại lúc gửi: đã đọc, tắt công tắc, chặn ⇒ bỏ, không gửi
    @Test
    void recheckAtSend() throws Exception {
        settings(TOKEN_USER_A, "{\"community\":true}");
        putDevice(UUID.randomUUID(), TOKEN_USER_A, "tok-a", "granted").andExpect(status().isOk());

        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        mvc.perform(authed(post(ApiPaths.NOTIFICATION_READ_ALL), TOKEN_USER_A)).andExpect(status().isOk());
        dispatcher.dispatch();
        assertThat(mock.sent()).isEmpty();
        assertThat(outbox()).isZero();

        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());
        settings(TOKEN_USER_A, "{\"community\":false}");
        dispatcher.dispatch();
        assertThat(mock.sent()).isEmpty();

        settings(TOKEN_USER_A, "{\"community\":true}");
        jdbc.update("DELETE FROM notification");
        jdbc.update("DELETE FROM community_post_like");
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        mvc.perform(authed(put(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", USER_B.toString())), TOKEN_USER_A))
                .andExpect(status().isOk());
        dispatcher.dispatch();
        assertThat(mock.sent()).isEmpty();
        assertThat(outbox()).isZero();
    }

    // TC-08: tối đa 60 lần đẩy mỗi giờ; vượt ⇒ chỉ ghi hộp
    @Test
    void rateLimit() throws Exception {
        settings(TOKEN_USER_A, "{\"community\":true}");
        putDevice(UUID.randomUUID(), TOKEN_USER_A, "tok-a", "granted").andExpect(status().isOk());
        for (int i = 0; i < 60; i++) {
            jdbc.update("INSERT INTO notification (id, recipient_id, type, target_kind, trip_id, job_id, option_count, "
                    + "created_at, read_at, pushed_at) VALUES (?, ?, 'plan.job.completed', 'plan_options', ?, ?, 1, "
                    + "now() - INTERVAL '10 minutes', now(), now() - INTERVAL '10 minutes')", UUID.randomUUID(),
                    USER_A, UUID.randomUUID(), UUID.randomUUID());
        }
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        assertThat(outbox()).isZero();
        assertThat(count("SELECT count(*) FROM notification WHERE type = 'feed.like.received'")).isEqualTo(1);

        jdbc.update("UPDATE notification SET pushed_at = now() - INTERVAL '61 minutes' WHERE pushed_at IS NOT NULL");
        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());
        assertThat(outbox()).isEqualTo(1);
    }

    // TC-09: máy chuyển tài khoản ⇒ bỏ đẩy đang chờ của tài khoản cũ; token dùng lại ở máy khác ⇒ máy cũ bị gỡ
    @Test
    void deviceTransfer() throws Exception {
        UUID device = UUID.randomUUID();
        settings(TOKEN_USER_A, "{\"community\":true}");
        putDevice(device, TOKEN_USER_A, "tok-shared", "granted").andExpect(status().isOk());
        like(SHARED_1, TOKEN_USER_B).andExpect(status().isOk());
        assertThat(outbox()).isEqualTo(1);

        putDevice(device, TOKEN_USER_B, "tok-shared", "granted").andExpect(status().isOk());
        assertThat(outbox()).isZero();
        assertThat(count("SELECT count(*) FROM notification_device WHERE account_id = ?", USER_B)).isEqualTo(1);
        mvc.perform(authed(delete(devicePath(device.toString())), TOKEN_USER_A)).andExpect(status().isNotFound());

        UUID other = UUID.randomUUID();
        // B có đẩy đang chờ tới máy cũ; token chuyển sang máy của A ⇒ máy cũ bị gỡ, đẩy chờ của B bỏ theo
        settings(TOKEN_USER_B, "{\"community\":true}");
        follow(USER_B, TOKEN_USER_A).andExpect(status().isOk());
        assertThat(outbox()).isEqualTo(1);
        putDevice(other, TOKEN_USER_A, "tok-shared", "granted").andExpect(status().isOk());
        assertThat(outbox()).isZero();
        assertThat(count("SELECT count(*) FROM notification_device")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM notification_device WHERE device_id = ?", other)).isEqualTo(1);
    }

    // TC-10: dọn máy 60 ngày không PUT; xoá tài khoản xoá máy
    @Test
    void cleanupAndAccountDeletion() throws Exception {
        putDevice(UUID.randomUUID(), TOKEN_USER_A, "tok-a", "granted").andExpect(status().isOk());
        jdbc.update("UPDATE notification_device SET updated_at = now() - INTERVAL '61 days'");
        cleanup.deleteExpired();
        assertThat(count("SELECT count(*) FROM notification_device")).isZero();

        // Hàng chờ quá 24 giờ ⇒ xoá
        settings(TOKEN_USER_A, "{\"community\":true}");
        putDevice(UUID.randomUUID(), TOKEN_USER_A, "tok-a", "granted").andExpect(status().isOk());
        follow(USER_A, TOKEN_USER_B).andExpect(status().isOk());
        assertThat(outbox()).isEqualTo(1);
        jdbc.update("UPDATE push_outbox SET created_at = now() - INTERVAL '25 hours'");
        cleanup.deleteExpired();
        assertThat(outbox()).isZero();

        UUID c = register(TOKEN_GOOGLE_NEW);
        putDevice(UUID.randomUUID(), TOKEN_GOOGLE_NEW, "tok-c", "granted").andExpect(status().isOk());
        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM notification_device WHERE account_id = ?", c)).isZero();
        assertThat(count("SELECT count(*) FROM notification_device WHERE fcm_token = 'tok-c'")).isZero();
    }

    // --- helpers ---

    static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String token) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private static String devicePath(String id) {
        return ApiPaths.NOTIFICATION_DEVICE.replace("{deviceId}", id);
    }

    private ResultActions putDevice(UUID device, String token, String fcmToken, String permission) throws Exception {
        return mvc.perform(authed(put(devicePath(device.toString())), token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"fcmToken\":\"" + fcmToken + "\",\"permission\":\"" + permission
                        + "\",\"platform\":\"android\",\"appVersion\":\"1.0.0\"}"));
    }

    private void settings(String token, String body) throws Exception {
        mvc.perform(authed(patch(ApiPaths.NOTIFICATION_SETTINGS), token).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isOk());
    }

    private ResultActions follow(UUID target, String token) throws Exception {
        return mvc.perform(authed(put(ApiPaths.COMMUNITY_PROFILE_FOLLOW.replace("{accountId}", target.toString())),
                token));
    }

    private ResultActions like(UUID post, String token) throws Exception {
        return mvc.perform(authed(put(ApiPaths.COMMUNITY_POST_LIKE.replace("{postId}", post.toString())), token));
    }

    private UUID register(String token) throws Exception {
        String res = mvc.perform(authed(post(ApiPaths.ACCOUNT_ME), token)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(res, "$.data.id"));
    }

    private int outbox() {
        return count("SELECT count(*) FROM push_outbox");
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
