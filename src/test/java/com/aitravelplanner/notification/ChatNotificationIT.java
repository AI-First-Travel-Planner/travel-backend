package com.aitravelplanner.notification;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.chat.ChatFixtures;
import com.aitravelplanner.chat.application.ChatService;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.integrations.push.MockPushSender;
import com.aitravelplanner.integrations.push.PushMessage;
import com.aitravelplanner.integrations.push.PushSender;
import com.aitravelplanner.notification.application.PushDispatcher;
import com.aitravelplanner.realtime.application.RealtimeConnection;
import com.aitravelplanner.realtime.application.RealtimeSessions;
import com.aitravelplanner.realtime.application.RealtimeTickets;
import com.aitravelplanner.support.WebLayerTest;
import com.fasterxml.jackson.databind.node.TextNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.chat.ChatFixtures.USER_A;
import static com.aitravelplanner.chat.ChatFixtures.USER_B;
import static com.aitravelplanner.chat.ChatFixtures.text;
import static com.aitravelplanner.chat.ChatFixtures.together;
import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-204, TASK-203 TC-3 · {@code notification-api.md} v0.2 §1.3, §3.2, §3.6, §3.7. A gửi, B nhận. */
@WebLayerTest
class ChatNotificationIT {

    private static final String SECRET = "Hẹn 8 giờ nhé";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    MediaStorage storage;

    @Autowired
    PushDispatcher dispatcher;

    @Autowired
    PushSender pushSender;

    @Autowired
    ChatService chat;

    @Autowired
    RealtimeSessions sessions;

    @Autowired
    TransactionTemplate tx;

    private ChatFixtures fx;
    private MockPushSender mock;
    private UUID c;

    @BeforeEach
    void setUp() throws Exception {
        mock = (MockPushSender) pushSender;
        fx = new ChatFixtures(mvc, jdbc, (MockMediaStorage) storage);
        reset();
        c = fx.open(TOKEN_USER_A, USER_B);
        settings("{\"messages\":true}");
        device("tok-b", TOKEN_USER_B);
    }

    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM push_outbox");
        jdbc.update("DELETE FROM notification_device");
        jdbc.update("DELETE FROM notification");
        jdbc.update("DELETE FROM notification_settings");
        fx.reset(seeder);
        mock.clear();
    }

    private void settings(String body) throws Exception {
        mvc.perform(authed(patch(ApiPaths.NOTIFICATION_SETTINGS), TOKEN_USER_B).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isOk());
    }

    private void device(String fcmToken, String token) throws Exception {
        mvc.perform(authed(put(ApiPaths.NOTIFICATION_DEVICE.replace("{deviceId}", UUID.randomUUID().toString())), token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"fcmToken\":\"" + fcmToken
                        + "\",\"permission\":\"granted\",\"platform\":\"android\",\"appVersion\":\"1.0.0\"}"))
                .andExpect(status().isOk());
    }

    private void fromA() throws Exception {
        fx.sent(TOKEN_USER_A, c, text(SECRET));
    }

    private ResultActions inbox(String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.NOTIFICATION_NOTIFICATIONS), token)).andExpect(status().isOk());
    }

    private int count(String sql, Object... args) {
        return fx.posts.count(sql, args);
    }

    private int rows() {
        return count("SELECT count(*) FROM notification WHERE type = 'chat.message.received'");
    }

    private int outbox() {
        return count("SELECT count(*) FROM push_outbox");
    }

    // AC-1, AC-3, TC-1, TC-2
    @Test
    void threeMessages_oneGroup_onePush_genericPayload() throws Exception {
        fromA();
        String key = UUID.randomUUID().toString();
        UUID clientId = UUID.randomUUID();
        fx.send(TOKEN_USER_A, c, key, clientId, text(SECRET)).andExpect(status().isCreated());
        fx.send(TOKEN_USER_A, c, key, clientId, text(SECRET));
        fx.send(TOKEN_USER_A, c, UUID.randomUUID().toString(), clientId, text(SECRET));
        fromA();

        inbox(TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].type").value("chat.message.received"))
                .andExpect(jsonPath("$.data[0].title").value("Tin nhắn"))
                .andExpect(jsonPath("$.data[0].body").value("Bạn có 3 tin nhắn mới"))
                .andExpect(jsonPath("$.data[0].groupedCount").value(3))
                .andExpect(jsonPath("$.data[0].target.kind").value("chat_conversation"))
                .andExpect(jsonPath("$.data[0].target.available").value(true))
                .andExpect(jsonPath("$.data[0].target.conversationId").value(c.toString()))
                .andExpect(jsonPath("$.data[0].target.accountId").value(USER_A.toString()));
        inbox(TOKEN_USER_A).andExpect(jsonPath("$.data", hasSize(0)));
        assertThat(outbox()).isEqualTo(1);

        dispatcher.dispatch();
        assertThat(mock.sent()).hasSize(1);
        PushMessage m = mock.sent().get(0);
        UUID id = jdbc.queryForObject("SELECT id FROM notification", UUID.class);
        assertThat(m).isEqualTo(new PushMessage("tok-b", "Bạn có tin nhắn mới", "chat.message.received", id));

        mvc.perform(authed(post(ApiPaths.NOTIFICATION_READ.replace("{notificationId}", id.toString())), TOKEN_USER_A))
                .andExpect(status().isNotFound());
        fromA();
        assertThat(outbox()).isZero();
        assertThat(rows()).isEqualTo(1);
    }

    @Test
    void otherTargets_haveNoConversationField() throws Exception {
        mvc.perform(authed(put(ApiPaths.COMMUNITY_PROFILE_FOLLOW.replace("{accountId}", USER_B.toString())),
                TOKEN_USER_A)).andExpect(status().isOk());
        inbox(TOKEN_USER_B).andExpect(jsonPath("$.data[0].target.kind").value("profile"))
                .andExpect(jsonPath("$.data[0].target.conversationId").doesNotHaveJsonPath());
    }

    // AC-2, TASK-203 AC-3: tắt sau khi xếp hàng
    @Test
    void switchOffOrMute_dropsOnlyChatPush_keepsInbox() throws Exception {
        settings("{\"community\":true}");
        mvc.perform(authed(put(ApiPaths.COMMUNITY_PROFILE_FOLLOW.replace("{accountId}", USER_B.toString())),
                TOKEN_USER_A)).andExpect(status().isOk());
        fromA();
        assertThat(outbox()).isEqualTo(2);
        settings("{\"messages\":false}");
        assertThat(outbox()).isEqualTo(1);
        assertThat(rows()).isEqualTo(1);

        settings("{\"messages\":true}");
        jdbc.update("DELETE FROM notification");
        fromA();
        assertThat(outbox()).isEqualTo(1);
        fx.mute(TOKEN_USER_B, c, "true").andExpect(status().isOk());
        assertThat(outbox()).isZero();
        assertThat(rows()).isEqualTo(1);
        jdbc.update("DELETE FROM notification");
        fromA();
        assertThat(outbox()).isZero();
        assertThat(rows()).isEqualTo(1);
        // Bật lại: tin sau là lần đầu nhóm đủ điều kiện, không đẩy bù tin cũ
        fx.mute(TOKEN_USER_B, c, "false").andExpect(status().isOk());
        assertThat(outbox()).isZero();
        fromA();
        assertThat(outbox()).isEqualTo(1);
        assertThat(rows()).isEqualTo(1);
    }

    @Test
    void recheckAtSend_mutedReadBlocked() throws Exception {
        fromA();
        jdbc.update("UPDATE chat_member SET is_muted = true WHERE account_id = ?", USER_B);
        dispatcher.dispatch();
        jdbc.update("UPDATE chat_member SET is_muted = false");
        jdbc.update("DELETE FROM notification");

        fromA();
        jdbc.update("UPDATE chat_member SET last_read_seq = 2 WHERE account_id = ?", USER_B);
        dispatcher.dispatch();
        jdbc.update("DELETE FROM notification");

        fromA();
        assertThat(outbox()).isEqualTo(1);
        fx.posts.block(USER_B, USER_A);
        dispatcher.dispatch();
        assertThat(outbox()).isZero();
        assertThat(mock.sent()).isEmpty();
        inbox(TOKEN_USER_B).andExpect(jsonPath("$.data", hasSize(0)));
    }

    // AC-5, TC-4
    @Test
    void readToEnd_closesGroup_partialDoesNot() throws Exception {
        fromA();
        fromA();
        fx.read(TOKEN_USER_B, c, "1").andExpect(status().isOk());
        assertThat(outbox()).isEqualTo(1);
        fromA();
        assertThat(rows()).isEqualTo(1);
        fx.read(TOKEN_USER_B, c, "3").andExpect(status().isOk());
        assertThat(outbox()).isZero();
        assertThat(count("SELECT count(*) FROM notification WHERE read_at IS NULL")).isEqualTo(1);
        fromA();
        assertThat(rows()).isEqualTo(2);
        assertThat(outbox()).isEqualTo(1);
        // Trả lời trong cuộc cũng là đã đọc
        fx.sent(TOKEN_USER_B, c, text("Ừ"));
        assertThat(outbox()).isZero();
    }

    @Test
    void groupWindowPassed_orInboxRead_newGroup() throws Exception {
        fromA();
        jdbc.update("UPDATE notification SET created_at = created_at - INTERVAL '6 minutes'");
        fromA();
        assertThat(rows()).isEqualTo(2);
        jdbc.update("UPDATE notification SET read_at = now()");
        fromA();
        assertThat(rows()).isEqualTo(3);
    }

    // AC-6, TC-5
    @Test
    void rollback_leavesNothing() throws Exception {
        BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        RealtimeConnection line = sessions.open(new RealtimeTickets.Grant(USER_B, UUID.randomUUID(), TOKEN_USER_B),
                new RealtimeConnection.Socket() {
                    @Override
                    public void send(String frame) {
                        frames.add(frame);
                    }

                    @Override
                    public void close(int code) {
                    }
                });
        try {
            assertThat(frames.poll(10, TimeUnit.SECONDS)).contains("hello");
            tx.executeWithoutResult(s -> {
                chat.send(new AccountRef(USER_A), c.toString(), new ChatService.SendFields(
                        new TextNode(UUID.randomUUID().toString()), new TextNode(SECRET), null, null, null, null));
                assertThat(rows()).isEqualTo(1);
                assertThat(outbox()).isEqualTo(1);
                s.setRollbackOnly();
            });
            assertThat(count("SELECT count(*) FROM chat_message")).isZero();
            assertThat(rows()).isZero();
            assertThat(outbox()).isZero();
            assertThat(dispatcher.dispatch()).isZero();
            line.pong();
            assertThat(frames.poll(10, TimeUnit.SECONDS)).contains("pong");
        } finally {
            line.closedByPeer();
        }
    }

    // AC-4
    @Test
    void pushLimits_areSeparate() throws Exception {
        pushed(60, true);
        fromA();
        assertThat(outbox()).isZero();
        settings("{\"community\":true}");
        mvc.perform(authed(put(ApiPaths.COMMUNITY_PROFILE_FOLLOW.replace("{accountId}", USER_B.toString())),
                TOKEN_USER_A)).andExpect(status().isOk());
        assertThat(outbox()).isEqualTo(1);

        jdbc.update("DELETE FROM notification");
        pushed(60, false);
        fromA();
        assertThat(outbox()).isEqualTo(1);
    }

    // AC-7, TC-6
    @Test
    void caps_areSeparate() throws Exception {
        pushed(200, true);
        pushed(200, false);
        fromA();
        assertThat(rows()).isEqualTo(200);
        assertThat(count("SELECT count(*) FROM notification WHERE conversation_id IS NULL")).isEqualTo(200);
        mvc.perform(authed(put(ApiPaths.COMMUNITY_PROFILE_FOLLOW.replace("{accountId}", USER_B.toString())),
                TOKEN_USER_A)).andExpect(status().isOk());
        assertThat(rows()).isEqualTo(200);
        assertThat(count("SELECT count(*) FROM notification WHERE conversation_id IS NULL")).isEqualTo(200);
        assertThat(count("SELECT count(*) FROM notification WHERE type = 'profile.follower.new'")).isEqualTo(1);
    }

    private void pushed(int n, boolean isChat) {
        for (int i = 0; i < n; i++) {
            if (isChat) {
                jdbc.update("INSERT INTO notification (id, recipient_id, type, target_kind, target_account_id, "
                        + "conversation_id, message_count, last_message_seq, created_at, read_at, pushed_at) VALUES "
                        + "(?, ?, 'chat.message.received', 'chat_conversation', ?, ?, 1, 1, "
                        + "now() - INTERVAL '10 minutes', now(), now() - INTERVAL '10 minutes')", UUID.randomUUID(),
                        USER_B, USER_A, UUID.randomUUID());
            } else {
                jdbc.update("INSERT INTO notification (id, recipient_id, type, target_kind, trip_id, job_id, "
                        + "option_count, created_at, read_at, pushed_at) VALUES (?, ?, 'plan.job.completed', "
                        + "'plan_options', ?, ?, 1, now() - INTERVAL '10 minutes', now(), "
                        + "now() - INTERVAL '10 minutes')", UUID.randomUUID(), USER_B, UUID.randomUUID(),
                        UUID.randomUUID());
            }
        }
    }

    // Hai người gửi chéo nhau và cùng đọc: không khoá chết, đếm đủ
    @Test
    void crossSendAndRead_noDeadlock() throws Exception {
        device("tok-a", TOKEN_USER_A);
        Callable<Integer> a = () -> fx.send(TOKEN_USER_A, c, text("a")).andReturn().getResponse().getStatus();
        Callable<Integer> b = () -> fx.send(TOKEN_USER_B, c, text("b")).andReturn().getResponse().getStatus();
        Callable<Integer> read = () -> fx.read(TOKEN_USER_B, c, "99").andReturn().getResponse().getStatus();
        for (int i = 0; i < 5; i++) {
            assertThat(together(List.of(a, b, read, a, b))).containsExactly(201, 201, 200, 201, 201);
        }
        assertThat(count("SELECT count(*) FROM chat_message")).isEqualTo(20);
        assertThat(count("SELECT CAST(sum(message_count) AS int) FROM notification WHERE recipient_id = ?", USER_B))
                .isEqualTo(10);
        assertThat(count("SELECT CAST(sum(message_count) AS int) FROM notification WHERE recipient_id = ?", USER_A))
                .isEqualTo(10);
    }

    // Người nhận đang xoá tài khoản (khoá tài khoản rồi mới khoá cuộc): lượt gửi chờ ở tài khoản, chưa giữ cuộc
    @Test
    void sendWhileRecipientDeleting_waitsBeforeLockingConversation() throws Exception {
        CompletableFuture<Integer> send = tx.execute(s -> {
            jdbc.queryForList("SELECT id FROM account WHERE id = ? FOR UPDATE", USER_B);
            CompletableFuture<Integer> f = CompletableFuture.supplyAsync(() -> {
                try {
                    return fx.send(TOKEN_USER_A, c, text("a")).andReturn().getResponse().getStatus();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            int waiting = 0;
            while (waiting == 0 && System.nanoTime() < until) {
                jdbc.queryForList("SELECT CAST(pg_stat_clear_snapshot() AS text)");
                waiting = count("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' "
                        + "AND datname = current_database()");
            }
            assertThat(waiting).isEqualTo(1);
            assertThat(jdbc.queryForList("SELECT id FROM chat_conversation WHERE id = ? FOR UPDATE NOWAIT", c))
                    .hasSize(1);
            return f;
        });
        assertThat(send.get(10, TimeUnit.SECONDS)).isEqualTo(201);
    }

    // Người gửi xoá tài khoản ⇒ dòng ở hộp người nhận đi theo (§3.7)
    @Test
    void senderDeletesAccount_rowGone() throws Exception {
        fromA();
        assertThat(rows()).isEqualTo(1);
        jdbc.update("DELETE FROM notification_actor WHERE actor_id = ?", USER_A);
        assertThat(rows()).isZero();
    }
}
