package com.aitravelplanner.common.api;

import java.util.Map;

/**
 * Lỗi nghiệp vụ có mã ({@code {DOMAIN}_{REASON}}). Bộ xử lý chung map sang HTTP + envelope (rule 04).
 * Message của exception chỉ là tên mã — không đưa dữ liệu người dùng vào.
 */
public class ApiException extends RuntimeException {

    private final ErrorCode code;
    private final transient Map<String, ?> details;

    public ApiException(ErrorCode code) {
        this(code, Map.of());
    }

    public ApiException(ErrorCode code, Map<String, ?> details) {
        super(code.name());
        this.code = code;
        this.details = details == null ? Map.of() : details;
    }

    public ErrorCode code() {
        return code;
    }

    public Map<String, ?> details() {
        return details;
    }
}
