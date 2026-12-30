package com.aitravelplanner.integrations.identity;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * {@link ContactVerificationSender} thật (TASK-185 §5): {@code accounts:signInWithCustomToken} lấy ID token mới, rồi
 * {@code accounts:sendOobCode} bằng ID token đó. Giới hạn chờ ngắn hơn {@link FirebaseAccountEmailSender} để cả request
 * §2.14 kịp trả trong 30 giây của App (§6.2). Không lưu {@code refreshToken}; thông điệp lỗi không chứa token hay khoá.
 */
public class FirebaseContactVerificationSender implements ContactVerificationSender {

    static final String PATH = "/v1/accounts:signInWithCustomToken";
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    static final Duration READ_TIMEOUT = Duration.ofSeconds(4);

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient http;
    private final String apiKey;
    private final AccountEmailSender mails;

    /** @param http từ {@link FirebaseAccountEmailSender#httpClient(String, Duration, Duration)} */
    public FirebaseContactVerificationSender(RestClient.Builder http, String apiKey) {
        this.http = http.build();
        this.apiKey = Objects.requireNonNull(apiKey, "apiKey");
        this.mails = new FirebaseAccountEmailSender(http, apiKey);
    }

    @Override
    public void send(String customToken) {
        mails.sendEmailVerification(exchange(customToken));
    }

    private String exchange(String customToken) {
        try {
            return http.post()
                    .uri(b -> b.path(PATH).queryParam("key", apiKey).build())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("token", customToken, "returnSecureToken", true))
                    .exchange((req, res) -> {
                        HttpStatusCode status = res.getStatusCode();
                        byte[] bytes = res.getBody().readAllBytes();
                        if (!status.is2xxSuccessful()) {
                            String code = FirebaseAccountEmailSender.errorCode(bytes);
                            throw unavailable("http " + status.value() + (code == null ? "" : " " + code));
                        }
                        return idToken(bytes);
                    });
        } catch (RestClientException e) {
            // Không giữ nguyên nhân: thông điệp lỗi mạng có URL chứa khoá
            throw unavailable(e.getClass().getSimpleName());
        }
    }

    private static String idToken(byte[] bytes) {
        String token;
        try {
            token = JSON.readTree(bytes).path("idToken").asText("");
        } catch (IOException e) {
            throw unavailable("unreadable response");
        }
        if (token.isBlank()) {
            throw unavailable("no idToken");
        }
        return token;
    }

    private static IdentityUnavailableException unavailable(String reason) {
        return new IdentityUnavailableException("firebase signInWithCustomToken failed: " + reason, null);
    }
}
