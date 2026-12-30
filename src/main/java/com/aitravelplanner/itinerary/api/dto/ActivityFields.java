package com.aitravelplanner.itinerary.api.dto;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Đọc {@code note}, {@code budgetVnd}, {@code backupPlaceId} đúng kiểu JSON, dùng chung cho {@code PATCH} và {@code PUT} (TASK-189): Jackson tự ép
 * {@code 5} thành chuỗi, {@code "1"} thành số nên không dùng kiểu Java trực tiếp. Sai kiểu ⇒ thêm lỗi, không nhắc lại giá trị.
 */
final class ActivityFields {

    private ActivityFields() {
    }

    static boolean isAbsent(JsonNode value) {
        return value == null || value.isNull() || value.isMissingNode();
    }

    static String note(JsonNode value, String field, List<FieldErrorItem> errors) {
        if (isAbsent(value)) {
            return null;
        }
        if (!value.isTextual()) {
            errors.add(malformed(field, "Không phải chuỗi"));
            return null;
        }
        return value.textValue();
    }

    /** Số nguyên quá lớn cho {@code long} vẫn đúng kiểu: trả giá trị biên để bộ kiểm báo ngoài khoảng. */
    static Long budget(JsonNode value, String field, List<FieldErrorItem> errors) {
        if (isAbsent(value)) {
            return null;
        }
        if (!value.isIntegralNumber()) {
            errors.add(malformed(field, "Không phải số nguyên"));
            return null;
        }
        return value.canConvertToLong() ? value.longValue()
                : value.bigIntegerValue().signum() > 0 ? Long.MAX_VALUE : Long.MIN_VALUE;
    }

    static UUID uuid(JsonNode value, String field, List<FieldErrorItem> errors) {
        if (isAbsent(value)) {
            return null;
        }
        try {
            UUID id = UUID.fromString(value.asText());
            if (value.isTextual() && id.toString().equalsIgnoreCase(value.textValue())) {
                return id;
            }
        } catch (IllegalArgumentException e) {
            // báo lỗi chung ở dưới
        }
        errors.add(malformed(field, "Không phải UUID"));
        return null;
    }

    static Integer version(JsonNode body, List<FieldErrorItem> errors) {
        JsonNode version = body.path("version");
        if (!version.isIntegralNumber() || !version.canConvertToInt()) {
            errors.add(malformed("version", "Thiếu hoặc không phải số nguyên"));
            return null;
        }
        return version.intValue();
    }

    static FieldErrorItem malformed(String field, String message) {
        return new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(), message);
    }

    static void requireNone(List<FieldErrorItem> errors) {
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
    }
}
