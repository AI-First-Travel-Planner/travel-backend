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

/** TASK-044 §10 TC-23 — kiểm mật khẩu qua {@code accounts:signInWithPassword} với máy chủ HTTP cục bộ (FR-T044-9). */
class FirebasePasswordCheckerTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static final String KEY = "web-key-0123456789";

    HttpServer server;
    volatile int status = 200;
    volatile String reply = "{\"localId\":\"uid-1\"}";
    volatile String seenPath;
    volatile String seenQuery;
    volatile String seenBody;
    FirebasePasswordChecker checker;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            seenPath = exchange.getRequestURI().getPath();
            seenQuery = exchange.getRequestURI().getRawQuery();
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
        checker = new FirebasePasswordChecker(FirebaseAccountEmailSender.httpClient(base), KEY);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    static String error(String message) {
        return "{\"error\":{\"code\":400,\"message\":\"" + message + "\"}}";
    }

    @Test
    void ok_returnsTrue_requestShape() throws Exception {
        assertThat(checker.check("84900000002@phone.invalid", "mat-khau-8")).isTrue();
        assertThat(seenPath).isEqualTo("/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword");
        assertThat(seenQuery).isEqualTo("key=" + KEY);
        JsonNode body = JSON.readTree(seenBody);
        assertThat(body.path("email").asText()).isEqualTo("84900000002@phone.invalid");
        assertThat(body.path("password").asText()).isEqualTo("mat-khau-8");
        assertThat(body.path("returnSecureToken").asBoolean(true)).isFalse();
    }

    @Test
    void wrongCredentials_returnFalse() {
        status = 400;
        for (String code : new String[]{"INVALID_PASSWORD", "INVALID_LOGIN_CREDENTIALS", "EMAIL_NOT_FOUND",
                "USER_DISABLED"}) {
            reply = error(code);
            assertThat(checker.check("a@phone.invalid", "x")).as(code).isFalse();
        }
    }

    @Test
    void tooManyAttempts_throwsLocked() {
        status = 400;
        reply = error("TOO_MANY_ATTEMPTS_TRY_LATER : Access to this account has been temporarily disabled");
        assertThatThrownBy(() -> checker.check("a@phone.invalid", "x"))
                .isInstanceOf(PasswordCheckLockedException.class);
    }

    @Test
    void serverErrorOrOther400_throwsUnavailable_withoutSecrets() {
        status = 500;
        reply = "{}";
        assertThatThrownBy(() -> checker.check("a@phone.invalid", "bi-mat"))
                .isInstanceOf(IdentityUnavailableException.class)
                .hasMessageNotContaining("bi-mat")
                .hasMessageNotContaining(KEY)
                .hasMessageNotContaining("a@phone.invalid");
        status = 400;
        reply = error("OPERATION_NOT_ALLOWED");
        assertThatThrownBy(() -> checker.check("a@phone.invalid", "x"))
                .isInstanceOf(IdentityUnavailableException.class);
    }

    @Test
    void networkError_throwsUnavailable() {
        server.stop(0);
        assertThatThrownBy(() -> checker.check("a@phone.invalid", "x"))
                .isInstanceOf(IdentityUnavailableException.class)
                .hasMessageNotContaining(KEY);
    }
}
