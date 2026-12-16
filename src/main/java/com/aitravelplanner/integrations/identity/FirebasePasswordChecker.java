package com.aitravelplanner.integrations.identity;

import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * {@link PasswordChecker} thật: Firebase Auth REST {@code accounts:signInWithPassword} (TASK-044 FR-T044-9).
 * {@code returnSecureToken = false}: không nhận token của IdP. Không thử lại; thông điệp lỗi không chứa email, mật khẩu
 * hay khoá.
 */
public class FirebasePasswordChecker implements PasswordChecker {

    static final String PATH = "/v1/accounts:signInWithPassword";

    private static final Set<String> WRONG = Set.of(
            "INVALID_PASSWORD", "INVALID_LOGIN_CREDENTIALS", "EMAIL_NOT_FOUND", "USER_DISABLED");
    private static final String LOCKED = "TOO_MANY_ATTEMPTS_TRY_LATER";

    private final RestClient http;
    private final String apiKey;

    public FirebasePasswordChecker(RestClient.Builder http, String apiKey) {
        this.http = http.build();
        this.apiKey = Objects.requireNonNull(apiKey, "apiKey");
    }

    @Override
    public boolean check(String email, String password) {
        try {
            return Boolean.TRUE.equals(http.post()
                    .uri(b -> b.path(PATH).queryParam("key", apiKey).build())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("email", email, "password", password, "returnSecureToken", false))
                    .exchange((req, res) -> {
                        HttpStatusCode status = res.getStatusCode();
                        byte[] bytes = res.getBody().readAllBytes();
                        if (status.is2xxSuccessful()) {
                            return true;
                        }
                        String code = FirebaseAccountEmailSender.errorCode(bytes);
                        if (status.value() == 400 && code != null && WRONG.contains(code)) {
                            return false;
                        }
                        if (LOCKED.equals(code)) {
                            throw new PasswordCheckLockedException("firebase " + code);
                        }
                        throw new IdentityUnavailableException(
                                "firebase signInWithPassword http " + status.value() + (code == null ? "" : " " + code),
                                null);
                    }));
        } catch (PasswordCheckLockedException | IdentityUnavailableException e) {
            throw e;
        } catch (RestClientException e) {
            // Không giữ nguyên nhân: thông điệp lỗi mạng có URL chứa khoá
            throw new IdentityUnavailableException("firebase signInWithPassword failed: " + e.getClass().getSimpleName(),
                    null);
        }
    }
}
