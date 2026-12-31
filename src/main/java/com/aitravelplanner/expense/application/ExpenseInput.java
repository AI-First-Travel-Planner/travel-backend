package com.aitravelplanner.expense.application;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.text.SearchText;
import com.aitravelplanner.expense.domain.Expense;
import com.aitravelplanner.expense.domain.ExpenseCategory;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Nội dung khoản chi sau khi kiểm ({@code expense-api.md} §2.3, §2.4). Ghi mới và sửa dùng chung một bộ kiểm: sửa là gộp
 * các field có mặt vào khoản đang có.
 */
public record ExpenseInput(long amountVnd, ExpenseCategory category, String description, LocalDate date,
                           UUID activityId, boolean activityGiven) {

    static final long MAX_AMOUNT = 10_000_000_000L;
    static final int DESCRIPTION_MAX = 100;

    /**
     * @param current khoản đang có khi sửa, {@code null} khi ghi mới
     * @throws ApiException {@code EXPENSE_VALIDATION_FAILED} kèm mọi lỗi trường
     */
    public static ExpenseInput parse(JsonNode body, Expense current, LocalDate today) {
        if (body == null || !body.isObject()) {
            throw new ApiException(ErrorCode.COMMON_BAD_REQUEST);
        }
        List<FieldErrorItem> errors = new ArrayList<>();

        long amount = current == null ? 0 : current.amountVnd();
        if (current == null || body.has("amountVnd")) {
            JsonNode n = body.path("amountVnd");
            if (n.isIntegralNumber() && n.canConvertToLong() && n.longValue() >= 1 && n.longValue() <= MAX_AMOUNT) {
                amount = n.longValue();
            } else {
                errors.add(error("amountVnd", "Số tiền từ 1 đến 10.000.000.000 đồng."));
            }
        }

        ExpenseCategory category = current == null ? null : current.category();
        if (current == null || body.has("category")) {
            category = ExpenseCategory.parse(body.path("category").textValue()).orElse(null);
            if (category == null) {
                errors.add(error("category", "Chọn một nhóm chi."));
            }
        }

        String description = null; // null ⇒ lấy tên nhóm chi
        if (body.hasNonNull("description")) {
            String text = body.get("description").textValue();
            if (text == null || !SearchText.isStorable(text)
                    || text.strip().codePointCount(0, text.strip().length()) > DESCRIPTION_MAX) {
                errors.add(error("description", "Mô tả tối đa 100 ký tự."));
            } else if (!text.isBlank()) {
                description = text.strip();
            }
        } else if (current != null && !body.has("description")
                && !current.description().equals(current.category().nameVi())) {
            description = current.description();
        }

        LocalDate date = current != null && !body.has("date") ? current.date() : today;
        if (body.hasNonNull("date")) {
            date = date(body.get("date").textValue());
            if (date == null) {
                errors.add(error("date", "Ngày chưa đúng dạng YYYY-MM-DD."));
            }
        }

        UUID activityId = current != null && !body.has("activityId") ? current.activityId() : null;
        if (body.hasNonNull("activityId")) {
            activityId = uuid(body.get("activityId").textValue());
            if (activityId == null) {
                errors.add(error("activityId", "Hoạt động chưa hợp lệ."));
            }
        }

        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.EXPENSE_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        return new ExpenseInput(amount, category, description == null ? category.nameVi() : description, date,
                activityId, body.hasNonNull("activityId"));
    }

    /** {@code version} của lần sửa (§2.4). */
    public static int version(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw new ApiException(ErrorCode.COMMON_BAD_REQUEST);
        }
        JsonNode n = body.path("version");
        if (!n.isIntegralNumber() || !n.canConvertToInt()) {
            throw new ApiException(ErrorCode.EXPENSE_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS,
                    List.of(error("version", "Thiếu version."))));
        }
        return n.intValue();
    }

    /** Đúng dạng {@code YYYY-MM-DD}, sai ⇒ {@code null}. */
    static LocalDate date(String raw) {
        try {
            return raw == null || raw.length() != 10 ? null : LocalDate.parse(raw);
        } catch (DateTimeParseException malformed) {
            return null;
        }
    }

    static UUID uuid(String raw) {
        try {
            return raw == null || raw.length() != 36 ? null : UUID.fromString(raw);
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    private static FieldErrorItem error(String field, String messageVi) {
        return new FieldErrorItem(field, ErrorCode.EXPENSE_VALIDATION_FAILED.name(), messageVi);
    }

    @Override
    public String toString() {
        return "ExpenseInput[]";
    }
}
