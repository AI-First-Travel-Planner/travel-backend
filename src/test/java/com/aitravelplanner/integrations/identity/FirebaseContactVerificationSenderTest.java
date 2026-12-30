package com.aitravelplanner.integrations.identity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-185 §10 TC-12 — đổi custom token rồi gửi thư, với máy chủ HTTP cục bộ. */
class FirebaseContactVerificationSenderTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static final String KEY = "web-key-0123456789";
    static final String CUSTOM = "custom-token-bi-mat";
    static final String ID_TOKEN = "id-token-moi-bi-mat";
    static final String EXCHANGE = "/identitytoolkit.googleapis.com/v1/accounts:signInWithCustomToken";
    static final String SEND = "/identitytoolkit.googleapis.com/v1/accounts:sendOobCode";

    record Seen(String path, String query, String locale, JsonNode body) {
    }

    record Reply(int status, String body, long delayMs) {
    }

    final List<Seen> seen = new CopyOnWriteArrayList<>();
    final Map<String, Reply> replies = new ConcurrentHashMap<>();
    HttpServer server;
    String base;
    FirebaseContactVerificationSender sender;

    @BeforeEach
    void start() throws IOException {
        replies.put(EXCHANGE, new Reply(200, "{\"idToken\":\"" + ID_TOKEN + "\",\"refreshToken\":\"r\"}", 0));
        replies.put(SEND, new Reply(200, "{\"email\":\"a@example.com\"}", 0));
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            seen.add(new Seen(path, exchange.getRequestURI().getRawQuery(),
                    exchange.getRequestHeaders().getFirst("X-Firebase-Locale"),
                    JSON.readTree(exchange.getRequestBody().readAllBytes())));
            Reply r = replies.get(path);
            try {
                Thread.sleep(r.delayMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = r.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(r.status(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        base = "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort()
                + "/identitytoolkit.googleapis.com";
        sender = sender(Duration.ofSeconds(2));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    FirebaseContactVerificationSender sender(Duration readTimeout) {
        return new FirebaseContactVerificationSender(
                FirebaseAccountEmailSender.httpClient(base, Duration.ofSeconds(2), readTimeout), KEY);
    }

    static String error(String message) {
        return "{\"error\":{\"code\":400,\"message\":\"" + message + "\"}}";
    }

    void assertFails(Class<? extends RuntimeException> type) {
        assertThatThrownBy(() -> sender.send(CUSTOM)).isInstanceOf(type).hasNoCause()
                .hasMessageNotContaining(CUSTOM).hasMessageNotContaining(ID_TOKEN).hasMessageNotContaining(KEY);
    }

    @Test
    void send_exchangesThenSendsWithNewIdToken() {
        sender.send(CUSTOM);
        assertThat(seen).extracting(Seen::path).containsExactly(EXCHANGE, SEND);
        assertThat(seen).allSatisfy(s -> assertThat(s.query()).isEqualTo("key=" + KEY));
        assertThat(seen.get(0).body().path("token").asText()).isEqualTo(CUSTOM);
        assertThat(seen.get(0).body().path("returnSecureToken").asBoolean()).isTrue();
        assertThat(seen.get(1).body().path("requestType").asText()).isEqualTo("VERIFY_EMAIL");
        assertThat(seen.get(1).body().path("idToken").asText()).isEqualTo(ID_TOKEN);
        assertThat(seen.get(1).locale()).isEqualTo("vi");
    }

    @Test
    void exchangeFails_noMailSent_withoutSecrets() {
        for (Reply r : List.of(new Reply(400, error("INVALID_CUSTOM_TOKEN"), 0), new Reply(500, "{}", 0),
                new Reply(200, "{}", 0), new Reply(200, "not json", 0))) {
            replies.put(EXCHANGE, r);
            assertFails(IdentityUnavailableException.class);
        }
        assertThat(seen).extracting(Seen::path).containsOnly(EXCHANGE);
    }

    @Test
    void sendFails_mapsErrors_withoutSecrets() {
        replies.put(SEND, new Reply(500, "{}", 0));
        assertFails(EmailSendFailedException.class);
        replies.put(SEND, new Reply(400, error("TOO_MANY_ATTEMPTS_TRY_LATER"), 0));
        assertFails(EmailRateLimitedException.class);
    }

    @Test
    void slowOrUnreachable_failsWithinTimeout() {
        assertThat(FirebaseContactVerificationSender.CONNECT_TIMEOUT).isEqualTo(Duration.ofSeconds(2));
        assertThat(FirebaseContactVerificationSender.READ_TIMEOUT).isEqualTo(Duration.ofSeconds(4));
        sender = sender(Duration.ofMillis(200));
        replies.put(EXCHANGE, new Reply(200, "{\"idToken\":\"" + ID_TOKEN + "\"}", 1_000));
        assertFails(IdentityUnavailableException.class);
        server.stop(0);
        assertFails(IdentityUnavailableException.class);
    }
}
