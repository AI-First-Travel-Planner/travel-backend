package com.aitravelplanner.realtime;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.chat.application.ChatEvents;
import com.aitravelplanner.chat.application.ChatService;
import com.aitravelplanner.chat.domain.ChatMessage;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ErrorResponseWriter;
import com.aitravelplanner.common.security.ApiAuthenticationEntryPoint;
import com.aitravelplanner.common.security.SecurityConfig;
import com.aitravelplanner.common.security.SessionGuard;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.realtime.api.RealtimeSocketHandler;
import com.aitravelplanner.realtime.api.RealtimeWebSocketConfig;
import com.aitravelplanner.realtime.application.RealtimeChatEvents;
import com.aitravelplanner.realtime.application.RealtimeSessionCheck;
import com.aitravelplanner.realtime.application.RealtimeSessions;
import com.aitravelplanner.realtime.application.RealtimeTickets;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.autoconfigure.websocket.servlet.WebSocketServletAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_EXPIRED;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * TASK-202 · {@code realtime-api.md} v0.1 §2.2, §3 · SP-14: WebSocket thật qua Tomcat và Spring Security, không cần
 * CSDL (nhắn riêng và tài khoản là bản giả). Luồng có CSDL ở {@code RealtimeSocketIT}.
 */
@SpringBootTest(classes = RealtimeSocketTest.App.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class RealtimeSocketTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final UUID C = UUID.randomUUID();
    private static final UUID CONVERSATION = UUID.randomUUID();

    @Configuration
    @EnableTransactionManagement
    @ImportAutoConfiguration({ServletWebServerFactoryAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
            WebMvcAutoConfiguration.class, JacksonAutoConfiguration.class, HttpMessageConvertersAutoConfiguration.class,
            SecurityAutoConfiguration.class, SecurityFilterAutoConfiguration.class,
            WebSocketServletAutoConfiguration.class})
    @Import({SecurityConfig.class, ApiAuthenticationEntryPoint.class, ErrorResponseWriter.class,
            RealtimeWebSocketConfig.class, RealtimeSocketHandler.class, RealtimeTickets.class, RealtimeSessions.class,
            RealtimeSessionCheck.class, RealtimeChatEvents.class})
    static class App {

        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        IdentityProvider identities() {
            return new MockIdentityProvider();
        }

        /** Giao dịch không có CSDL, đủ để kiểm phát sau commit. */
        @Bean
        PlatformTransactionManager transactions() {
            return new AbstractPlatformTransactionManager() {
                @Override
                protected Object doGetTransaction() {
                    return new Object();
                }

                @Override
                protected void doBegin(Object transaction, TransactionDefinition definition) {
                }

                @Override
                protected void doCommit(DefaultTransactionStatus status) {
                }

                @Override
                protected void doRollback(DefaultTransactionStatus status) {
                }
            };
        }
    }

    @MockitoBean
    ChatService chat;

    @MockitoBean
    AccountService accounts;

    @MockitoBean
    SessionGuard guard;

    @Autowired
    RealtimeTickets tickets;

    @Autowired
    RealtimeSessions sessions;

    @Autowired
    ApplicationEventPublisher events;

    @Autowired
    PlatformTransactionManager transactions;

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Client> clients = new java.util.ArrayList<>();
    private final List<UUID> accountsUsed = List.of(A, B, C);

    @BeforeEach
    void setUp() {
        when(accounts.findRef("mock-user-a")).thenReturn(Optional.of(new AccountRef(A)));
        when(accounts.findRef("mock-user-b")).thenReturn(Optional.of(new AccountRef(B)));
        when(accounts.findRef("mock-google-new")).thenReturn(Optional.of(new AccountRef(C)));
        when(guard.statusOf(any(), any())).thenReturn(SessionGuard.Status.ACTIVE);
        when(chat.messageFor(eq(CONVERSATION), any(), any())).thenAnswer(i -> {
            UUID viewer = i.getArgument(2);
            return Optional.of(message(i.getArgument(1), viewer));
        });
        when(chat.canView(eq(CONVERSATION), any())).thenReturn(true);
    }

    @AfterEach
    void tearDown() throws Exception {
        for (Client c : clients) {
            c.socket.abort();
        }
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (accountsUsed.stream().anyMatch(a -> !sessions.of(a).isEmpty()) && System.nanoTime() < until) {
            Thread.sleep(20);
        }
        accountsUsed.forEach(a -> assertThat(sessions.of(a)).isEmpty());
    }

    private static ChatMessage message(UUID id, UUID viewer) {
        return new ChatMessage(id, CONVERSATION, null, 1, 1, "text", null, viewer.equals(A), "Chào Đà Lạt", null, false,
                null, null, false, null, 0, false, false, false, Instant.parse("2026-12-31T03:00:00Z"));
    }

    static final class Client implements WebSocket.Listener {

        final BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        final CompletableFuture<Integer> closed = new CompletableFuture<>();
        private final StringBuilder part = new StringBuilder();
        WebSocket socket;

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            part.append(data);
            if (last) {
                frames.add(part.toString());
                part.setLength(0);
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int code, String reason) {
            closed.complete(code);
            return null;
        }

        String next(String type) throws InterruptedException {
            String frame = frames.poll(5, TimeUnit.SECONDS);
            assertThat(frame).as("frame " + type).isNotNull();
            assertThat(JsonPath.<String>read(frame, "$.type")).isEqualTo(type);
            return frame;
        }

        void ping() {
            socket.sendText("{\"type\":\"ping\"}", true).join();
        }

        /** Không có khung nào khác xếp trước {@code pong}. */
        void nothingBeforePong() throws InterruptedException {
            ping();
            next("pong");
        }

        int closeCode() throws Exception {
            return closed.get(5, TimeUnit.SECONDS);
        }
    }

    private String ticket(UUID account, UUID device, String token) {
        return tickets.issue(new RealtimeTickets.Grant(account, device, token));
    }

    private URI uri(String ticket) {
        return URI.create("ws://localhost:" + port + ApiPaths.REALTIME_SOCKET + (ticket == null ? "" : "?ticket=" + ticket));
    }

    private Client connect(String ticket) throws Exception {
        Client c = new Client();
        c.socket = http.newWebSocketBuilder().buildAsync(uri(ticket), c).join();
        clients.add(c);
        c.next("hello");
        return c;
    }

    private Client connect(UUID account, String token) throws Exception {
        return connect(ticket(account, UUID.randomUUID(), token));
    }

    private HttpResponse<?> refused(String ticket) {
        CompletionException e = catchThrowableOfType(CompletionException.class,
                () -> http.newWebSocketBuilder().buildAsync(uri(ticket), new Client()).join());
        assertThat(e).hasCauseInstanceOf(WebSocketHandshakeException.class);
        return ((WebSocketHandshakeException) e.getCause()).getResponse();
    }

    private void commit(Object... published) {
        new TransactionTemplate(transactions).executeWithoutResult(s -> {
            for (Object e : published) {
                events.publishEvent(e);
            }
        });
    }

    private static ChatEvents.MessageCreated created(UUID message) {
        return new ChatEvents.MessageCreated(CONVERSATION, message, 1, A, B, Instant.now());
    }

    // AC-1
    @Test
    void ticket_opensOnce() throws Exception {
        String ticket = ticket(A, UUID.randomUUID(), TOKEN_USER_A);
        connect(ticket).nothingBeforePong();
        assertThat(refused(ticket).statusCode()).isEqualTo(401);
        assertThat(refused(null).statusCode()).isEqualTo(401);
        assertThat(refused("x").statusCode()).isEqualTo(401);
    }

    // AC-6, TC-5
    @Test
    void handshake_refusedBeforeUpgrade() {
        assertThat(refused(ticket(A, UUID.randomUUID(), TOKEN_EXPIRED)).statusCode()).isEqualTo(401);
        when(guard.statusOf(any(), any())).thenReturn(SessionGuard.Status.TOKEN_REVOKED);
        assertThat(refused(ticket(A, UUID.randomUUID(), TOKEN_USER_A)).statusCode()).isEqualTo(401);
        when(guard.statusOf(any(), any())).thenReturn(SessionGuard.Status.IDENTITY_DELETED);
        assertThat(refused(ticket(A, UUID.randomUUID(), TOKEN_USER_A)).statusCode()).isEqualTo(403);
        when(guard.statusOf(any(), any())).thenThrow(new IllegalStateException("db"));
        assertThat(refused(ticket(A, UUID.randomUUID(), TOKEN_USER_A)).statusCode()).isEqualTo(503);
    }

    @Test
    void sixthDevice_429_sameDeviceReplaces() throws Exception {
        UUID device = UUID.randomUUID();
        Client first = connect(ticket(A, device, TOKEN_USER_A));
        for (int i = 0; i < 4; i++) {
            connect(A, TOKEN_USER_A);
        }
        HttpResponse<?> full = refused(ticket(A, UUID.randomUUID(), TOKEN_USER_A));
        assertThat(full.statusCode()).isEqualTo(429);
        assertThat(full.headers().firstValueAsLong("Retry-After")).isPresent();
        Client again = connect(ticket(A, device, TOKEN_USER_A));
        assertThat(first.closeCode()).isEqualTo(4409);
        again.nothingBeforePong();
    }

    // AC-2, TC-2
    @Test
    void created_reachesBothMembers_notOthers() throws Exception {
        Client a = connect(A, TOKEN_USER_A);
        Client b = connect(B, TOKEN_USER_B);
        Client c = connect(C, MockIdentityProvider.TOKEN_GOOGLE_NEW);
        UUID message = UUID.randomUUID();
        commit(created(message));
        String toB = b.next("chat.message.created");
        assertThat(JsonPath.<String>read(toB, "$.data.conversationId")).isEqualTo(CONVERSATION.toString());
        assertThat(JsonPath.<String>read(toB, "$.data.message.id")).isEqualTo(message.toString());
        assertThat(JsonPath.<String>read(toB, "$.data.message.text")).isEqualTo("Chào Đà Lạt");
        assertThat(JsonPath.<Boolean>read(toB, "$.data.message.isMine")).isFalse();
        assertThat(JsonPath.<String>read(toB, "$.data.message.createdAt")).startsWith("2026-12-31T03:00:00");
        assertThat(JsonPath.<Boolean>read(a.next("chat.message.created"), "$.data.message.isMine")).isTrue();
        c.nothingBeforePong();
    }

    @Test
    void updatedReadMuted_reachRightAccounts() throws Exception {
        Client a = connect(A, TOKEN_USER_A);
        Client b = connect(B, TOKEN_USER_B);
        commit(new ChatEvents.MessageUpdated(CONVERSATION, UUID.randomUUID(), List.of(A, B)));
        a.next("chat.message.updated");
        b.next("chat.message.updated");
        commit(new ChatEvents.ConversationRead(CONVERSATION, A, 3), new ChatEvents.ConversationMuted(CONVERSATION, A,
                true));
        assertThat(JsonPath.<String>read(a.next("chat.conversation.changed"), "$.data.reason")).isEqualTo("read");
        assertThat(JsonPath.<String>read(a.next("chat.conversation.changed"), "$.data.reason")).isEqualTo("muted");
        b.nothingBeforePong();
    }

    @Test
    void rollback_sendsNothing() throws Exception {
        Client b = connect(B, TOKEN_USER_B);
        new TransactionTemplate(transactions).executeWithoutResult(s -> {
            events.publishEvent(created(UUID.randomUUID()));
            s.setRollbackOnly();
        });
        b.nothingBeforePong();
    }

    // AC-4
    @Test
    void blockedMidSession_stopsContent() throws Exception {
        Client b = connect(B, TOKEN_USER_B);
        when(chat.messageFor(any(), any(), eq(B))).thenReturn(Optional.empty());
        commit(created(UUID.randomUUID()));
        b.nothingBeforePong();
    }

    @Test
    void revokedMidSession_closes4401WithoutData() throws Exception {
        Client b = connect(B, TOKEN_USER_B);
        when(guard.statusOf(any(), any())).thenReturn(SessionGuard.Status.TOKEN_REVOKED);
        commit(created(UUID.randomUUID()));
        assertThat(b.closeCode()).isEqualTo(4401);
        assertThat(b.frames).isEmpty();
    }

    // AC-5
    @Test
    void lostLastFrame_resyncWithoutAnotherMessage() throws Exception {
        Client b = connect(B, TOKEN_USER_B);
        when(chat.messageFor(any(), any(), eq(B))).thenThrow(new IllegalStateException("db"));
        commit(created(UUID.randomUUID()));
        assertThat(JsonPath.<String>read(b.next("resync"), "$.data.scope")).isEqualTo("all");
    }

    @Test
    void otherInput_ignored() throws Exception {
        Client a = connect(A, TOKEN_USER_A);
        for (String s : List.of("x", "[]", "null", "{\"type\":\"chat.send\"}", "{\"type\":1}")) {
            a.socket.sendText(s, true).join();
        }
        a.nothingBeforePong();
    }

    @Test
    void otherMethodsAndPaths_stillNeedBearer() throws Exception {
        for (String path : List.of(ApiPaths.REALTIME_SOCKET + "/x", ApiPaths.REALTIME + "/y")) {
            assertThat(status("GET", path)).isEqualTo(401);
        }
        assertThat(status("POST", ApiPaths.REALTIME_SOCKET)).isEqualTo(401);
        assertThat(status("GET", ApiPaths.REALTIME_SOCKET)).isEqualTo(401);
        // Có vé nhưng không xin nâng cấp: không mở được gì.
        assertThat(status("GET", ApiPaths.REALTIME_SOCKET + "?ticket=" + ticket(A, UUID.randomUUID(), TOKEN_USER_A)))
                .isEqualTo(400);
    }

    private int status(String method, String path) throws Exception {
        return http.send(java.net.http.HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, java.net.http.HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void ticketAndText_notLogged(CapturedOutput output) throws Exception {
        LoggerFactory.getLogger(RealtimeSocketTest.class).warn("log-is-captured");
        String ok = ticket(B, UUID.randomUUID(), TOKEN_USER_B);
        String bad = ticket(B, UUID.randomUUID(), TOKEN_EXPIRED);
        Client b = connect(ok);
        refused(bad);
        when(chat.messageFor(any(), any(), eq(B))).thenThrow(new IllegalStateException("Chào Đà Lạt"));
        commit(created(UUID.randomUUID()));
        b.next("resync");
        assertThat(output.getAll()).contains("log-is-captured").contains("realtime frame not built")
                .doesNotContain(ok, bad, TOKEN_USER_B, "Chào Đà Lạt");
    }
}
