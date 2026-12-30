package com.aitravelplanner.chat.application;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.text.SearchText;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Kiểm từng trường của tin ({@code chat-api.md} v0.1 §2.5, §2.11), gom mọi lỗi rồi {@link #rejectIfAny()} trả một
 * {@code 422}. Lỗi chỉ nêu tên trường, không nhắc lại giá trị.
 */
final class ChatInput {

    static final int MAX_TEXT = 2000;
    static final int MAX_SHARE_TEXT = 500;
    static final int MAX_RECIPIENTS = 10;

    private final ErrorCode code;
    private final List<FieldErrorItem> errors = new ArrayList<>();

    ChatInput(ErrorCode code) {
        this.code = code;
    }

    UUID requiredId(String field, JsonNode n) {
        UUID id = uuid(n);
        return id == null ? invalid(field) : id;
    }

    UUID optionalId(String field, JsonNode n) {
        return absent(n) ? null : requiredId(field, n);
    }

    /** Chữ đã cắt khoảng trắng hai đầu; không gửi, {@code null}, toàn khoảng trắng ⇒ {@code null}. */
    String text(JsonNode n, int max) {
        if (absent(n)) {
            return null;
        }
        if (!n.isTextual()) {
            return invalid("text");
        }
        String s = n.textValue().strip();
        if (s.codePointCount(0, s.length()) > max || !SearchText.isStorable(s)) {
            return invalid("text");
        }
        return s.isEmpty() ? null : s;
    }

    /** Tối đa một trường được gửi; trường thừa bị báo lỗi. */
    void atMostOne(Map<String, JsonNode> fields) {
        fields.entrySet().stream().filter(e -> !absent(e.getValue())).skip(1).forEach(e -> invalid(e.getKey()));
    }

    /** 1–{@link #MAX_RECIPIENTS} người, không trùng. */
    List<UUID> recipients(JsonNode n) {
        if (absent(n) || !n.isArray() || n.isEmpty() || n.size() > MAX_RECIPIENTS) {
            return invalid("accountIds");
        }
        Set<UUID> ids = new LinkedHashSet<>();
        for (JsonNode item : n) {
            UUID id = uuid(item);
            if (id == null || !ids.add(id)) {
                return invalid("accountIds");
            }
        }
        return List.copyOf(ids);
    }

    /** Số nguyên từ 0; lớn hơn {@code long} ⇒ {@code Long.MAX_VALUE}. */
    long nonNegative(String field, JsonNode n) {
        if (absent(n) || !n.isIntegralNumber() || n.bigIntegerValue().signum() < 0) {
            invalid(field);
            return 0;
        }
        return n.canConvertToLong() ? n.longValue() : Long.MAX_VALUE;
    }

    boolean bool(String field, JsonNode n) {
        if (absent(n) || !n.isBoolean()) {
            invalid(field);
            return false;
        }
        return n.booleanValue();
    }

    <T> T invalid(String field) {
        errors.add(new FieldErrorItem(field, code.name(), code.messageVi()));
        return null;
    }

    boolean hasErrors() {
        return !errors.isEmpty();
    }

    void rejectIfAny() {
        if (hasErrors()) {
            throw new ApiException(code, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
    }

    /** Lỗi ở một trường của query. */
    static ApiException queryError(String field) {
        return new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS,
                List.of(new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(),
                        ErrorCode.COMMON_VALIDATION_FAILED.messageVi()))));
    }

    private static boolean absent(JsonNode n) {
        return n == null || n.isNull();
    }

    private static UUID uuid(JsonNode n) {
        if (n == null || !n.isTextual()) {
            return null;
        }
        try {
            return UUID.fromString(n.textValue());
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }
}
