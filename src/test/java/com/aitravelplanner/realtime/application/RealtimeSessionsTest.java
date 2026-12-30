package com.aitravelplanner.realtime.application;

import com.aitravelplanner.account.application.SignedOutEvent;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.realtime.application.RealtimeSessionCheck.State;
import com.aitravelplanner.realtime.application.RealtimeTickets.Grant;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** TASK-202 TC-3, TC-4: trần kết nối, thay thiết bị, heartbeat, mất khung, mất phiên. */
class RealtimeSessionsTest {

    /** Chạy khi test bảo chạy, để dựng được hàng đầy và thứ tự. */
    static final class Manual extends AbstractExecutorService {

        private final List<Runnable> waiting = new ArrayList<>();
        private boolean stopped;

        void runAll() {
            while (!waiting.isEmpty()) {
                waiting.remove(0).run();
            }
        }

        @Override
        public void execute(Runnable command) {
            waiting.add(command);
        }

        @Override
        public void shutdown() {
            stopped = true;
            runAll();
        }

        @Override
        public List<Runnable> shutdownNow() {
            stopped = true;
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return stopped;
        }

        @Override
        public boolean isTerminated() {
            return stopped;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return stopped;
        }
    }

    static final class FakeSocket implements RealtimeConnection.Socket {

        final List<String> frames = new ArrayList<>();
        Integer closedWith;
        boolean broken;

        @Override
        public void send(String frame) throws IOException {
            if (broken) {
                throw new IOException("broken");
            }
            frames.add(frame);
        }

        @Override
        public void close(int code) {
            assertThat(closedWith).isNull();
            closedWith = code;
        }

        List<String> types() {
            return frames.stream().map(f -> JsonPath.<String>read(f, "$.type")).toList();
        }
    }

    private final RealtimeTicketsTest.MovingClock clock = new RealtimeTicketsTest.MovingClock();
    private final RealtimeSessionCheck check = mock(RealtimeSessionCheck.class);
    private final Manual pool = new Manual();
    private final UUID account = UUID.randomUUID();
    private RealtimeSessions sessions;

    @BeforeEach
    void setUp() {
        when(check.stateOf(any(), any())).thenReturn(State.ACTIVE);
        sessions = new RealtimeSessions(check, new ObjectMapper().registerModule(new JavaTimeModule()), clock, pool);
        sessions.start();
    }

    @AfterEach
    void tearDown() {
        sessions.stop();
    }

    private Grant grant(UUID device) {
        return new Grant(account, device, "token");
    }

    private static void chat(RealtimeConnection c, String type) {
        c.chat(type, () -> Optional.of(Map.of("k", type)));
    }

    // AC-3
    @Test
    void sameDevice_replacesOnlyAfterNewOneIsOpen() {
        UUID device = UUID.randomUUID();
        FakeSocket old = new FakeSocket();
        FakeSocket fresh = new FakeSocket();
        sessions.open(grant(device), old);
        pool.runAll();
        assertThat(sessions.hold(account, device)).isTrue();
        assertThat(old.closedWith).isNull();
        RealtimeConnection current = sessions.open(grant(device), fresh);
        pool.runAll();
        assertThat(old.closedWith).isEqualTo(4409);
        assertThat(fresh.types()).containsExactly("hello");
        assertThat(sessions.of(account)).containsExactly(current);
    }

    @Test
    void sixthDevice_refused_holdsCountAndExpire() {
        List<UUID> devices = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            UUID device = UUID.randomUUID();
            devices.add(device);
            assertThat(sessions.hold(account, device)).isTrue();
        }
        assertThat(sessions.hold(account, UUID.randomUUID())).isFalse();
        assertThat(sessions.hold(account, devices.get(0))).isTrue();
        assertThat(sessions.hold(UUID.randomUUID(), UUID.randomUUID())).isTrue();
        devices.forEach(d -> sessions.open(grant(d), new FakeSocket()));
        assertThat(sessions.hold(account, UUID.randomUUID())).isFalse();
        sessions.of(account).get(0).closedByPeer();
        assertThat(sessions.hold(account, UUID.randomUUID())).isTrue();
        assertThat(sessions.hold(account, UUID.randomUUID())).isFalse();
        clock.advance(RealtimeSessions.HOLD);
        assertThat(sessions.hold(account, UUID.randomUUID())).isTrue();
    }

    @Test
    void hello_goesFirst_thenInOrder() {
        FakeSocket socket = new FakeSocket();
        RealtimeConnection c = sessions.open(grant(UUID.randomUUID()), socket);
        chat(c, "a");
        chat(c, "b");
        c.pong();
        c.pong();
        pool.runAll();
        assertThat(socket.types()).containsExactly("hello", "a", "b", "pong");
        assertThat(JsonPath.<Integer>read(socket.frames.get(0), "$.data.heartbeatSeconds")).isEqualTo(25);
        assertThat(JsonPath.<Map<String, Object>>read(socket.frames.get(3), "$.data")).isEmpty();
        assertThat(socket.frames).allSatisfy(f ->
                assertThat(UUID.fromString(JsonPath.read(f, "$.id")).version()).isEqualTo(7));
    }

    // AC-5, TC-4: hàng đầy, không có tin nào sau đó
    @Test
    void overflow_becomesOneResync_keepsHelloAndPong() {
        FakeSocket socket = new FakeSocket();
        RealtimeConnection c = sessions.open(grant(UUID.randomUUID()), socket);
        c.pong();
        for (int i = 0; i < RealtimeConnection.MAX_QUEUED - 1; i++) {
            chat(c, "x");
        }
        pool.runAll();
        assertThat(socket.types()).containsExactly("hello", "pong", "resync");
        assertThat(JsonPath.<String>read(socket.frames.get(2), "$.data.scope")).isEqualTo("all");
        assertThat(socket.closedWith).isNull();
    }

    @Test
    void frameNotBuilt_orTooLarge_becomesResync() {
        FakeSocket socket = new FakeSocket();
        RealtimeConnection c = sessions.open(grant(UUID.randomUUID()), socket);
        c.chat("x", () -> {
            throw new IllegalStateException("db");
        });
        pool.runAll();
        assertThat(socket.types()).containsExactly("hello", "resync");
        c.chat("x", () -> Optional.of("ă".repeat(9_000)));
        pool.runAll();
        assertThat(socket.types()).containsExactly("hello", "resync", "resync");
        assertThat(socket.frames).allSatisfy(f -> assertThat(f.getBytes(StandardCharsets.UTF_8))
                .hasSizeLessThanOrEqualTo(16 * 1024));
    }

    @Test
    void cannotSendResync_closes1011() {
        FakeSocket socket = new FakeSocket();
        RealtimeConnection c = sessions.open(grant(UUID.randomUUID()), socket);
        pool.runAll();
        c.chat("x", () -> {
            socket.broken = true;
            throw new IllegalStateException("db");
        });
        pool.runAll();
        assertThat(socket.closedWith).isEqualTo(1011);
        assertThat(sessions.of(account)).isEmpty();
    }

    @Test
    void noAccess_skipsFrame() {
        FakeSocket socket = new FakeSocket();
        RealtimeConnection c = sessions.open(grant(UUID.randomUUID()), socket);
        c.chat("x", Optional::empty);
        pool.runAll();
        assertThat(socket.types()).containsExactly("hello");
        assertThat(socket.closedWith).isNull();
    }

    // AC-4, AC-6
    @Test
    void sessionLost_closesBeforeData() {
        assertThat(closeCodeWhen(State.SESSION_ENDED)).isEqualTo(4401);
        assertThat(closeCodeWhen(State.ACCOUNT_GONE)).isEqualTo(4403);
        assertThat(closeCodeWhen(State.UNKNOWN)).isEqualTo(1011);
    }

    private Integer closeCodeWhen(State state) {
        FakeSocket socket = new FakeSocket();
        when(check.stateOf(any(), any())).thenReturn(State.ACTIVE);
        RealtimeConnection c = sessions.open(grant(UUID.randomUUID()), socket);
        pool.runAll();
        when(check.stateOf(any(), any())).thenReturn(state);
        chat(c, "x");
        chat(c, "y");
        pool.runAll();
        assertThat(socket.types()).containsExactly("hello");
        return socket.closedWith;
    }

    @Test
    void ping_checksSession() {
        FakeSocket socket = new FakeSocket();
        RealtimeConnection c = sessions.open(grant(UUID.randomUUID()), socket);
        pool.runAll();
        when(check.stateOf(any(), any())).thenReturn(State.SESSION_ENDED);
        c.pong();
        pool.runAll();
        assertThat(socket.closedWith).isEqualTo(4401);
    }

    // Đăng xuất bằng token đã làm mới: đóng kết nối và bỏ vé của đúng lần đăng nhập đó
    @Test
    void signOut_closesSameSignInOnly_evenAfterRefresh() {
        RealtimeTickets tickets = new RealtimeTickets(clock);
        FakeSocket phone = new FakeSocket();
        FakeSocket tablet = new FakeSocket();
        sessions.open(new Grant(account, UUID.randomUUID(), "phone-old"), phone);
        sessions.open(new Grant(account, UUID.randomUUID(), "tablet"), tablet);
        String phoneTicket = tickets.issue(new Grant(account, UUID.randomUUID(), "phone-old"));
        String tabletTicket = tickets.issue(new Grant(account, UUID.randomUUID(), "tablet"));
        when(check.isSameSignIn("phone-old", "phone-new")).thenReturn(true);
        new RealtimeSignOut(sessions, tickets, check).on(new SignedOutEvent(account, "phone-new"));
        pool.runAll();
        assertThat(phone.closedWith).isEqualTo(4401);
        assertThat(tablet.closedWith).isNull();
        assertThat(tickets.redeem(phoneTicket)).isEmpty();
        assertThat(tickets.redeem(tabletTicket)).isPresent();
    }

    @Test
    void sameSignIn_byTokenOrAuthTime() {
        RealtimeSessionCheck real = new RealtimeSessionCheck(new MockIdentityProvider(), null, null);
        String a = MockIdentityProvider.TOKEN_USER_A;
        assertThat(real.isSameSignIn(a, a)).isTrue();
        assertThat(real.isSameSignIn(a + "@100", MockIdentityProvider.TOKEN_USER_B + "@100")).isTrue();
        assertThat(real.isSameSignIn(a + "@100", a + "@200")).isFalse();
        assertThat(real.isSameSignIn(a, a + "@200")).isFalse();
        assertThat(real.isSameSignIn("rác", a + "@200")).isFalse();
    }

    // Nhiều máy mạng yếu không làm máy khác chờ
    @Test
    void stalledSockets_doNotDelayOthers() throws Exception {
        RealtimeSessions real = new RealtimeSessions(check, new ObjectMapper().registerModule(new JavaTimeModule()),
                clock);
        real.start();
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch stalled = new CountDownLatch(20);
        try {
            for (int i = 0; i < 20; i++) {
                real.open(new Grant(UUID.randomUUID(), UUID.randomUUID(), "token"), new RealtimeConnection.Socket() {
                    @Override
                    public void send(String frame) {
                        stalled.countDown();
                        try {
                            release.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }

                    @Override
                    public void close(int code) {
                    }
                });
            }
            assertThat(stalled.await(10, TimeUnit.SECONDS)).isTrue();
            CountDownLatch healthy = new CountDownLatch(1);
            real.open(grant(UUID.randomUUID()), new RealtimeConnection.Socket() {
                @Override
                public void send(String frame) {
                    healthy.countDown();
                }

                @Override
                public void close(int code) {
                }
            });
            assertThat(healthy.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            release.countDown();
            real.stop();
        }
    }

    @Test
    void silentOver60Seconds_closes4408() {
        FakeSocket quiet = new FakeSocket();
        FakeSocket alive = new FakeSocket();
        sessions.open(grant(UUID.randomUUID()), quiet);
        RealtimeConnection c = sessions.open(grant(UUID.randomUUID()), alive);
        clock.advance(Duration.ofSeconds(60));
        c.seen();
        sessions.sweep();
        pool.runAll();
        assertThat(quiet.closedWith).isNull();
        clock.advance(Duration.ofSeconds(1));
        sessions.sweep();
        pool.runAll();
        assertThat(quiet.closedWith).isEqualTo(4408);
        assertThat(alive.closedWith).isNull();
    }

    @Test
    void stop_closes1001_andRefusesNew() {
        FakeSocket socket = new FakeSocket();
        sessions.open(grant(UUID.randomUUID()), socket);
        sessions.stop();
        assertThat(socket.closedWith).isEqualTo(1001);
        FakeSocket late = new FakeSocket();
        sessions.open(grant(UUID.randomUUID()), late);
        pool.runAll();
        assertThat(late.closedWith).isEqualTo(1011);
        assertThat(late.frames).isEmpty();
    }
}
