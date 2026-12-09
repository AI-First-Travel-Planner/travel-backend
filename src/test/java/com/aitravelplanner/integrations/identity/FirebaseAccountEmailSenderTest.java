package com.aitravelplanner.integrations.identity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-034 §10 TC-17 → TC-19 — gọi {@code accounts:sendOobCode} với máy chủ HTTP cục bộ. */
class FirebaseAccountEmailSenderTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static final String KEY = "web-key-0123456789";

    HttpServer server;
    volatile int status = 200;
    volatile String reply = "{\"email\":\"user-a@example.com\"}";
    volatile String seenPath;
    volatile String seenQuery;
    volatile String seenLocale;
    volatile String seenBody;
    FirebaseAccountEmailSender sender;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            seenPath = exchange.getRequestURI().getPath();
            seenQuery = exchange.getRequestURI().getRawQuery();
            seenLocale = exchange.getRequestHeaders().getFirst("X-Firebase-Locale");
            try (InputStream in = exchange.getRequestBody()) {
                seenBody = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        String base = "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort()
                + "/identitytoolkit.googleapis.com";
        sender = new FirebaseAccountEmailSender(FirebaseAccountEmailSender.httpClient(base), KEY);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    static String error(String message) {
        return "{\"error\":{\"code\":400,\"message\":\"" + message + "\",\"errors\":[]}}";
    }

    @Test
    void tc17_passwordReset_request() throws Exception {
        sender.sendPasswordReset("user-a@example.com");

        assertThat(seenPath).isEqualTo("/identitytoolkit.googleapis.com/v1/accounts:sendOobCode");
        assertThat(seenQuery).isEqualTo("key=" + KEY);
        assertThat(seenLocale).isEqualTo("vi");
        JsonNode body = JSON.readTree(seenBody);
        assertThat(body.path("requestType").asText()).isEqualTo("PASSWORD_RESET");
        assertThat(body.path("email").asText()).isEqualTo("user-a@example.com");
        assertThat(body.has("idToken")).isFalse();
    }

    @Test
    void tc17_verifyEmail_request() throws Exception {
        sender.sendEmailVerification("id-token-abc");

        assertThat(seenLocale).isEqualTo("vi");
        JsonNode body = JSON.readTree(seenBody);
        assertThat(body.path("requestType").asText()).isEqualTo("VERIFY_EMAIL");
        assertThat(body.path("idToken").asText()).isEqualTo("id-token-abc");
        assertThat(body.has("email")).isFalse();
    }

    @Test
    void tc18_emailNotFound() {
        status = 400;
        reply = error("EMAIL_NOT_FOUND");
        assertThatThrownBy(() -> sender.sendPasswordReset("x@example.com"))
                .isInstanceOf(EmailRecipientNotFoundException.class);
    }

    @Test
    void tc18_tooManyAttempts() {
        status = 400;
        reply = error("TOO_MANY_ATTEMPTS_TRY_LATER");
        assertThatThrownBy(() -> sender.sendEmailVerification("t"))
                .isInstanceOf(EmailRateLimitedException.class);
    }

    @Test
    void tc18_resetExceedLimit_withSuffix() {
        status = 400;
        reply = error("RESET_PASSWORD_EXCEED_LIMIT : Too many attempts");
        assertThatThrownBy(() -> sender.sendPasswordReset("x@example.com"))
                .isInstanceOf(EmailRateLimitedException.class);
    }

    @Test
    void tc18_serverError() {
        status = 500;
        reply = "oops";
        assertThatThrownBy(() -> sender.sendPasswordReset("x@example.com"))
                .isInstanceOf(EmailSendFailedException.class)
                .hasMessageNotContaining(KEY);
    }

    @Test
    void tc18_otherClientError() {
        status = 400;
        reply = error("INVALID_ID_TOKEN");
        assertThatThrownBy(() -> sender.sendEmailVerification("t"))
                .isInstanceOf(EmailSendFailedException.class)
                .isNotInstanceOf(EmailRateLimitedException.class);
    }

    @Test
    void networkFailure_sendFailedWithoutKey() {
        server.stop(0);
        assertThatThrownBy(() -> sender.sendPasswordReset("x@example.com"))
                .isInstanceOf(EmailSendFailedException.class)
                .hasMessageNotContaining(KEY);
    }

    @Test
    void tc19_baseUrl() {
        assertThat(FirebaseAccountEmailSender.baseUrl(null))
                .isEqualTo("https://identitytoolkit.googleapis.com");
        assertThat(FirebaseAccountEmailSender.baseUrl(" "))
                .isEqualTo("https://identitytoolkit.googleapis.com");
        assertThat(FirebaseAccountEmailSender.baseUrl("localhost:9099"))
                .isEqualTo("http://localhost:9099/identitytoolkit.googleapis.com");
    }
}
