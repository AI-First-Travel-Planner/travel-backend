package com.aitravelplanner.common.api;

import java.util.Map;

/**
 * Lỗi nghiệp vụ có mã ({@code {DOMAIN}_{REASON}}). Bộ xử lý chung map sang HTTP + envelope (rule 04).
 * Message của exception chỉ là tên mã — không đưa dữ liệu người dùng vào.
 */
public class ApiException extends RuntimeException {

    private final ErrorCode code;
    private final transient Map<String, ?> details;
    private final Long retryAfterSeconds;

    public ApiException(ErrorCode code) {
        this(code, Map.of());
    }

    public ApiException(ErrorCode code, Map<String, ?> details) {
        this(code, details, null);
    }

    /** {@code retryAfterSeconds} khác null ⇒ response có header {@code Retry-After} (TASK-044, {@code AUTH_SIGN_IN_LOCKED}). */
    public ApiException(ErrorCode code, Map<String, ?> details, Long retryAfterSeconds) {
        super(code.name());
        this.code = code;
        this.details = details == null ? Map.of() : details;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public Long retryAfterSeconds() {
        return retryAfterSeconds;
    }

    public ErrorCode code() {
        return code;
    }

    public Map<String, ?> details() {
        return details;
    }
}
