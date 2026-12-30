package com.aitravelplanner.realtime;

import com.aitravelplanner.chat.ChatFixtures;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.community.CommunityHideIT;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.realtime.application.RealtimeConnection;
import com.aitravelplanner.realtime.application.RealtimeSessions;
import com.aitravelplanner.realtime.application.RealtimeTickets;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.chat.ChatFixtures.USER_A;
import static com.aitravelplanner.chat.ChatFixtures.USER_B;
import static com.aitravelplanner.chat.ChatFixtures.id;
import static com.aitravelplanner.chat.ChatFixtures.text;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-202 TC-2, TC-3 với CSDL thật: API nhắn riêng phát đúng khung tới đúng người. Đường dây là bản giả; bắt tay và
 * WebSocket thật ở {@link RealtimeSocketTest}.
 */
@WebLayerTest
class RealtimeSocketIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    MediaStorage storage;

    @Autowired
    RealtimeSessions sessions;

    private ChatFixtures fx;
    private final List<Line> lines = new ArrayList<>();

    /** Một thiết bị đang nối. */
    private static final class Line implements RealtimeConnection.Socket {

        private final BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        private RealtimeConnection connection;

        @Override
        public void send(String frame) {
            frames.add(frame);
        }

        @Override
        public void close(int code) {
            frames.add("{\"type\":\"close-" + code + "\"}");
        }

        String next(String type) throws InterruptedException {
            String frame = frames.poll(10, TimeUnit.SECONDS);
            assertThat(frame).as("frame " + type).isNotNull();
            assertThat(JsonPath.<String>read(frame, "$.type")).isEqualTo(type);
            return frame;
        }

        void nothing() throws InterruptedException {
            connection.pong();
            next("pong");
        }
    }

    @BeforeEach
    void setUp() {
        fx = new ChatFixtures(mvc, jdbc, (MockMediaStorage) storage);
        fx.reset(seeder);
    }

    @AfterEach
    void tearDown() {
        lines.forEach(l -> l.connection.closedByPeer());
        fx.reset(seeder);
    }

    private Line connect(UUID account, String token) throws Exception {
        Line line = new Line();
        line.connection = sessions.open(new RealtimeTickets.Grant(account, UUID.randomUUID(), token), line);
        lines.add(line);
        line.next("hello");
        return line;
    }

    private static <T> T at(String frame, String path) {
        return JsonPath.read(frame, path);
    }

    @Test
    void send_reachesMembersOnly_retrySendsNothing() throws Exception {
        UUID other = CommunityHideIT.register(mvc, TOKEN_GOOGLE_NEW);
        UUID c = fx.open(TOKEN_USER_A, USER_B);
        Line a = connect(USER_A, TOKEN_USER_A);
        Line b = connect(USER_B, TOKEN_USER_B);
        Line outsider = connect(other, TOKEN_GOOGLE_NEW);
        String key = UUID.randomUUID().toString();
        UUID clientId = UUID.randomUUID();
        UUID message = id(fx.send(TOKEN_USER_A, c, key, clientId, text("Chào")).andExpect(status().isCreated()));

        String toA = a.next("chat.message.created");
        assertThat(JsonPath.<String>read(toA, "$.data.message.clientMessageId")).isEqualTo(clientId.toString());
        String toB = b.next("chat.message.created");
        assertThat(JsonPath.<String>read(toB, "$.data.conversationId")).isEqualTo(c.toString());
        assertThat(JsonPath.<String>read(toB, "$.data.message.id")).isEqualTo(message.toString());
        assertThat(RealtimeSocketIT.<Object>at(toB, "$.data.message.clientMessageId")).isNull();
        assertThat(JsonPath.<Boolean>read(toB, "$.data.message.isMine")).isFalse();

        fx.send(TOKEN_USER_A, c, key, clientId, text("Chào"));
        fx.send(TOKEN_USER_A, c, UUID.randomUUID().toString(), clientId, text("Chào"));
        fx.send(TOKEN_USER_A, c, "").andExpect(status().isUnprocessableEntity());
        a.nothing();
        b.nothing();
        outsider.nothing();
    }

    @Test
    void heartReadMuteRecall_onlyRealChanges() throws Exception {
        UUID c = fx.open(TOKEN_USER_A, USER_B);
        UUID message = fx.sent(TOKEN_USER_A, c, text("Chào"));
        Line a = connect(USER_A, TOKEN_USER_A);
        Line b = connect(USER_B, TOKEN_USER_B);

        fx.heart(TOKEN_USER_B, c, message, true);
        fx.heart(TOKEN_USER_B, c, message, true);
        assertThat(JsonPath.<Integer>read(a.next("chat.message.updated"), "$.data.message.heartCount")).isEqualTo(1);
        assertThat(JsonPath.<Boolean>read(b.next("chat.message.updated"), "$.data.message.isHeartedByMe")).isTrue();

        fx.read(TOKEN_USER_B, c, "1").andExpect(status().isOk());
        fx.read(TOKEN_USER_B, c, "1").andExpect(status().isOk());
        fx.mute(TOKEN_USER_B, c, "true").andExpect(status().isOk());
        fx.mute(TOKEN_USER_B, c, "true").andExpect(status().isOk());
        assertThat(JsonPath.<String>read(b.next("chat.conversation.changed"), "$.data.reason")).isEqualTo("read");
        assertThat(JsonPath.<String>read(b.next("chat.conversation.changed"), "$.data.reason")).isEqualTo("muted");
        b.nothing();

        fx.recall(TOKEN_USER_A, c, message).andExpect(status().isOk());
        fx.recall(TOKEN_USER_A, c, message).andExpect(status().isOk());
        String recalled = a.next("chat.message.updated");
        assertThat(JsonPath.<Boolean>read(recalled, "$.data.message.recalled")).isTrue();
        assertThat(RealtimeSocketIT.<Object>at(recalled, "$.data.message.text")).isNull();
        a.nothing();
        b.next("chat.message.updated");
        b.nothing();
    }

    @Test
    void replying_marksRead_forMyOtherDevices() throws Exception {
        UUID c = fx.open(TOKEN_USER_A, USER_B);
        fx.sent(TOKEN_USER_A, c, text("Chào"));
        Line b = connect(USER_B, TOKEN_USER_B);
        fx.sent(TOKEN_USER_B, c, text("Ừ"));
        b.next("chat.message.created");
        assertThat(JsonPath.<String>read(b.next("chat.conversation.changed"), "$.data.reason")).isEqualTo("read");
        fx.sent(TOKEN_USER_B, c, text("Mai nhé"));
        b.next("chat.message.created");
        b.nothing();
    }

    @Test
    void signOut_withRefreshedToken_closesSocket() throws Exception {
        Line old = connect(USER_A, TOKEN_USER_A + "@1700000000");
        Line otherSignIn = connect(USER_A, TOKEN_USER_A + "@1700000500");
        // Token khác, cùng lần đăng nhập: "0" ở đầu không đổi auth_time
        fx.perform(post(ApiPaths.ACCOUNT_SIGN_OUT), TOKEN_USER_A + "@01700000000").andExpect(status().is2xxSuccessful());
        old.next("close-4401");
        otherSignIn.nothing();
    }

    @Test
    void blocked_receivesNothingMore() throws Exception {
        UUID c = fx.open(TOKEN_USER_A, USER_B);
        fx.sent(TOKEN_USER_A, c, text("Chào"));
        Line b = connect(USER_B, TOKEN_USER_B);
        fx.posts.block(USER_B, USER_A);
        fx.send(TOKEN_USER_A, c, text("Còn đó không")).andExpect(status().isNotFound());
        b.nothing();
    }
}
