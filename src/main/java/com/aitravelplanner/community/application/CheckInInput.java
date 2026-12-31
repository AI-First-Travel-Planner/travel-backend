package com.aitravelplanner.community.application;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.domain.CheckInVisibility;
import com.aitravelplanner.community.domain.FourRatings;
import com.aitravelplanner.place.domain.Place.Coordinates;
import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Kiểm từng trường của bài check-in ({@code community-api.md} v0.3 §2.12), gom mọi lỗi rồi {@link #rejectIfAny()} trả
 * {@code 422 COMMON_VALIDATION_FAILED}. Lỗi chỉ nêu tên trường, không nhắc lại giá trị. Trường sai trả giá trị tạm,
 * không được dùng trước khi gọi {@link #rejectIfAny()}.
 */
final class CheckInInput {

    static final int MAX_PHOTOS = 6;
    static final int MAX_STORY = 2000;
    static final long MAX_COST_VND = 10_000_000_000L;
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    private final List<FieldErrorItem> errors = new ArrayList<>();

    /** Quá số ảnh có mã riêng và được báo trước mọi lỗi trường. */
    static void requirePhotoLimit(JsonNode mediaIds) {
        if (mediaIds != null && mediaIds.isArray() && mediaIds.size() > MAX_PHOTOS) {
            throw new ApiException(ErrorCode.COMMUNITY_PHOTO_LIMIT_EXCEEDED);
        }
    }

    UUID placeId(JsonNode n) {
        UUID id = uuid(n);
        return id == null ? invalid("placeId") : id;
    }

    /** Không gửi, {@code null} ⇒ {@code null}. */
    UUID optionalTripId(JsonNode n) {
        return absent(n) ? null : tripId(n);
    }

    UUID tripId(JsonNode n) {
        UUID id = uuid(n);
        return id == null ? invalid("tripId") : id;
    }

    List<UUID> mediaIds(JsonNode n) {
        if (absent(n) || !n.isArray() || n.isEmpty()) {
            return invalid("mediaIds");
        }
        Set<UUID> ids = new LinkedHashSet<>();
        for (JsonNode item : n) {
            UUID id = uuid(item);
            if (id == null || !ids.add(id)) {
                return invalid("mediaIds");
            }
        }
        return List.copyOf(ids);
    }

    /** Chữ đã làm sạch; độ dài đo trên chữ người dùng gửi. Không gửi, {@code null}, rỗng ⇒ {@code null}. */
    String story(JsonNode n) {
        if (absent(n)) {
            return null;
        }
        if (!n.isTextual()) {
            return invalid("story");
        }
        String s = n.textValue().strip();
        if (s.codePointCount(0, s.length()) > MAX_STORY || !storable(s)) {
            return invalid("story");
        }
        return StoryText.clean(s);
    }

    FourRatings ratings(JsonNode n) {
        if (absent(n)) {
            return FourRatings.NONE;
        }
        if (!n.isObject()) {
            invalid("ratings");
            return FourRatings.NONE;
        }
        return new FourRatings(star(n, "food"), star(n, "price"), star(n, "space"), star(n, "service"));
    }

    private Integer star(JsonNode ratings, String side) {
        JsonNode n = ratings.get(side);
        if (absent(n)) {
            return null;
        }
        boolean ok = n.isIntegralNumber() && n.canConvertToInt() && n.intValue() >= 1 && n.intValue() <= 5;
        return ok ? Integer.valueOf(n.intValue()) : invalid("ratings." + side);
    }

    Long costVnd(JsonNode n) {
        if (absent(n)) {
            return null;
        }
        boolean ok = n.isIntegralNumber() && n.canConvertToLong() && n.longValue() >= 1
                && n.longValue() <= MAX_COST_VND;
        return ok ? Long.valueOf(n.longValue()) : invalid("costVnd");
    }

    CheckInVisibility visibility(JsonNode n) {
        return n != null && n.isTextual()
                ? CheckInVisibility.parse(n.textValue()).orElseGet(() -> invalid("visibility"))
                : invalid("visibility");
    }

    /** Không gửi ⇒ {@code today}; sau {@code today} ⇒ lỗi. */
    LocalDate visitedOn(JsonNode n, LocalDate today) {
        if (absent(n)) {
            return today;
        }
        if (!n.isTextual() || !DATE.matcher(n.textValue()).matches()) {
            return invalid("visitedOn");
        }
        try {
            LocalDate d = LocalDate.parse(n.textValue());
            return d.isAfter(today) || d.getYear() < 1 ? invalid("visitedOn") : d;
        } catch (DateTimeParseException e) {
            return invalid("visitedOn");
        }
    }

    Coordinates location(JsonNode n) {
        if (absent(n)) {
            return null;
        }
        BigDecimal lat = degrees(n.get("lat"), 90);
        BigDecimal lng = degrees(n.get("lng"), 180);
        return lat == null || lng == null ? invalid("location") : new Coordinates(lat, lng);
    }

    private static BigDecimal degrees(JsonNode n, int max) {
        if (n == null || !n.isNumber()) {
            return null;
        }
        double v = n.doubleValue();
        return Double.isFinite(v) && Math.abs(v) <= max ? BigDecimal.valueOf(v) : null;
    }

    int version(JsonNode n) {
        if (n == null || !n.isIntegralNumber() || !n.canConvertToInt() || n.intValue() < 1) {
            invalid("version");
            return 0;
        }
        return n.intValue();
    }

    /** Từ khoá tìm nơi, đã cắt khoảng trắng, 2–100 ký tự; không gửi ⇒ {@code null}. */
    String keyword(JsonNode n) {
        if (absent(n)) {
            return null;
        }
        String s = n.isTextual() ? n.textValue().strip() : "";
        int length = s.codePointCount(0, s.length());
        return length < 2 || length > 100 ? invalid("q") : s;
    }

    int limit(JsonNode n, int defaultValue, int max) {
        if (absent(n)) {
            return defaultValue;
        }
        if (!n.isIntegralNumber() || !n.canConvertToInt() || n.intValue() < 1 || n.intValue() > max) {
            invalid("limit");
            return defaultValue;
        }
        return n.intValue();
    }

    void rejectIfAny() {
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
    }

    /** Lỗi {@code 422} ở một trường, cho kiểm tra cần dữ liệu khác (loại nơi). */
    static ApiException error(String field) {
        return new ApiException(ErrorCode.COMMON_VALIDATION_FAILED,
                Map.of(ApiError.DETAIL_FIELD_ERRORS, List.of(item(field))));
    }

    private <T> T invalid(String field) {
        errors.add(item(field));
        return null;
    }

    private static FieldErrorItem item(String field) {
        return new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(),
                ErrorCode.COMMON_VALIDATION_FAILED.messageVi());
    }

    private static boolean absent(JsonNode n) {
        return n == null || n.isNull();
    }

    /** Postgres không lưu được ký tự rỗng và nửa cặp thay thế Unicode. */
    private static boolean storable(String s) {
        return s.indexOf('\u0000') < 0 && s.codePoints().noneMatch(c -> c >= 0xD800 && c <= 0xDFFF);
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
