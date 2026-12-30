package com.aitravelplanner.integrations.identity;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * {@link AccountEmailSender} thật: Firebase Auth REST {@code accounts:sendOobCode} (ADR-E06 sửa 09/12/2026 S1, S4;
 * TASK-034 FR-T034-1, FR-T034-2). Header {@code X-Firebase-Locale: vi} để Firebase dùng mẫu thư tiếng Việt.
 * Không thử lại; thông điệp lỗi không chứa email, token hay khoá.
 */
public class FirebaseAccountEmailSender implements AccountEmailSender {

    static final String DEFAULT_BASE_URL = "https://identitytoolkit.googleapis.com";
    static final String PATH = "/v1/accounts:sendOobCode";
    static final String LOCALE_HEADER = "X-Firebase-Locale";
    static final String LOCALE = "vi";
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

    private static final Set<String> RATE_LIMITED = Set.of(
            "TOO_MANY_ATTEMPTS_TRY_LATER", "RESET_PASSWORD_EXCEED_LIMIT", "QUOTA_EXCEEDED");
    private static final String NOT_FOUND = "EMAIL_NOT_FOUND";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final RestClient http;
    private final String apiKey;

    public FirebaseAccountEmailSender(RestClient.Builder http, String apiKey) {
        this.http = http.build();
        this.apiKey = Objects.requireNonNull(apiKey, "apiKey");
    }

    /** Có emulator ⇒ {@code http://<host>/identitytoolkit.googleapis.com} (ADR-E06 sửa 09/12/2026 S3). */
    public static String baseUrl(String emulatorHost) {
        if (emulatorHost == null || emulatorHost.isBlank()) {
            return DEFAULT_BASE_URL;
        }
        return "http://" + emulatorHost.trim() + "/identitytoolkit.googleapis.com";
    }

    public static RestClient.Builder httpClient(String baseUrl) {
        return httpClient(baseUrl, CONNECT_TIMEOUT, READ_TIMEOUT);
    }

    static RestClient.Builder httpClient(String baseUrl, Duration connectTimeout, Duration readTimeout) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(connectTimeout).build());
        factory.setReadTimeout(readTimeout);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory);
    }

    @Override
    public void sendPasswordReset(String email) {
        send(Map.of("requestType", "PASSWORD_RESET", "email", email));
    }

    @Override
    public void sendEmailVerification(String idToken) {
        send(Map.of("requestType", "VERIFY_EMAIL", "idToken", idToken));
    }

    private void send(Map<String, String> body) {
        try {
            http.post()
                    .uri(b -> b.path(PATH).queryParam("key", apiKey).build())
                    .header(LOCALE_HEADER, LOCALE)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .exchange((req, res) -> {
                        HttpStatusCode status = res.getStatusCode();
                        byte[] bytes = res.getBody().readAllBytes();
                        if (!status.is2xxSuccessful()) {
                            throw failure(status, bytes);
                        }
                        return null;
                    });
        } catch (EmailSendFailedException | EmailRateLimitedException | EmailRecipientNotFoundException e) {
            throw e;
        } catch (RestClientException e) {
            // Không giữ nguyên nhân: thông điệp lỗi mạng có URL chứa khoá
            throw new EmailSendFailedException("firebase sendOobCode failed: " + e.getClass().getSimpleName());
        }
    }

    private static RuntimeException failure(HttpStatusCode status, byte[] bytes) {
        String code = errorCode(bytes);
        if (code != null && RATE_LIMITED.contains(code)) {
            return new EmailRateLimitedException("firebase " + code);
        }
        if (NOT_FOUND.equals(code)) {
            return new EmailRecipientNotFoundException("firebase " + code);
        }
        return new EmailSendFailedException("firebase http " + status.value() + (code == null ? "" : " " + code));
    }

    /** {@code error.message} có thể kèm mô tả sau mã, ví dụ {@code RESET_PASSWORD_EXCEED_LIMIT : …}. */
    static String errorCode(byte[] bytes) {
        try {
            String message = JSON.readTree(bytes).path("error").path("message").asText("");
            String code = message.split("[\\s:]", 2)[0];
            return code.matches("[A-Z_]+") ? code : null;
        } catch (IOException e) {
            return null;
        }
    }
}
