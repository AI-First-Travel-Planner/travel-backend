package com.aitravelplanner.common.api;

import com.aitravelplanner.common.web.CorrelationIdFilter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Phần {@code error} của envelope. {@code details} luôn có {@code correlationId};
 * thêm {@code fieldErrors} (§3.4 account-api) hoặc khoá riêng của từng mã lỗi (vd {@code reason}).
 */
public record ApiError(String code, String messageVi, String messageEn, Map<String, Object> details) {

    public static final String DETAIL_CORRELATION_ID = "correlationId";
    public static final String DETAIL_FIELD_ERRORS = "fieldErrors";

    public static ApiError of(ErrorCode code) {
        return of(code, Map.of());
    }

    public static ApiError of(ErrorCode code, Map<String, ?> extraDetails) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(DETAIL_CORRELATION_ID, CorrelationIdFilter.current());
        if (extraDetails != null) {
            details.putAll(extraDetails);
        }
        return new ApiError(code.name(), code.messageVi(), code.messageEn(), details);
    }

    public static ApiError withFieldErrors(ErrorCode code, List<FieldErrorItem> fieldErrors) {
        return of(code, Map.of(DETAIL_FIELD_ERRORS, fieldErrors));
    }
}
