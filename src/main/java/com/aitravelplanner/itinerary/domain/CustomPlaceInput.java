package com.aitravelplanner.itinerary.domain;

import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.PlaceOrigin;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Nơi người dùng tự gõ tên hoặc ghim trên bản đồ ({@code custom} của {@code itinerary-api.md} §2.11, TASK-172 §6.1) — hàm
 * thuần. Tên, địa chỉ giữ đúng như đã nhận. Có {@code errors} thì không được lưu; lỗi và {@link #toString} không nhắc lại giá
 * trị đã gửi vì có thể là nhà riêng.
 */
public record CustomPlaceInput(PlaceOrigin origin, PlaceType kind, String name, String address, Double lat, Double lng,
                               List<FieldErrorItem> errors) {

    private static final int MAX_NAME = 100;
    private static final int MAX_ADDRESS = 200;

    /** @param custom đối tượng JSON {@code custom}, {@code kind} đã kiểm */
    public static CustomPlaceInput read(PlaceOrigin origin, PlaceType kind, JsonNode custom) {
        List<FieldErrorItem> errors = new ArrayList<>();
        JsonNode name = custom.path("name");
        if (!isStorable(name, MAX_NAME) || isBlank(name.textValue())) {
            errors.add(invalid("custom.name"));
        }
        JsonNode address = custom.path("address");
        boolean hasAddress = custom.hasNonNull("address");
        if (hasAddress && !isStorable(address, MAX_ADDRESS)) {
            errors.add(invalid("custom.address"));
        }
        JsonNode at = custom.path("coordinates");
        boolean pinned = origin == PlaceOrigin.USER_PINNED;
        if (pinned ? !isWithin(at.path("lat"), 90) || !isWithin(at.path("lng"), 180)
                : custom.hasNonNull("coordinates")) {
            errors.add(invalid("custom.coordinates"));
        }
        return new CustomPlaceInput(origin, kind, name.textValue(), hasAddress ? address.textValue() : null,
                pinned ? at.path("lat").doubleValue() : null, pinned ? at.path("lng").doubleValue() : null,
                List.copyOf(errors));
    }

    /**
     * Chuỗi mà PostgreSQL lưu được, độ dài đếm theo mã Unicode như {@code varchar(n)}: không có ký tự rỗng, không có nửa cặp
     * thay thế.
     */
    private static boolean isStorable(JsonNode value, int max) {
        return value.isTextual() && value.textValue().codePointCount(0, value.textValue().length()) <= max
                && value.textValue().codePoints().noneMatch(c -> c == 0
                || c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE);
    }

    /** Khác {@link String#isBlank}: khoảng trắng không ngắt cũng tính là trống. */
    private static boolean isBlank(String value) {
        return value.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c));
    }

    private static boolean isWithin(JsonNode value, int limit) {
        return value.isNumber() && Math.abs(value.doubleValue()) <= limit;
    }

    private static FieldErrorItem invalid(String field) {
        return new FieldErrorItem(field, ErrorCode.ITINERARY_CUSTOM_PLACE_INVALID.name(),
                ErrorCode.ITINERARY_CUSTOM_PLACE_INVALID.messageVi());
    }

    @Override
    public String toString() {
        return "CustomPlaceInput[origin=" + origin + ", kind=" + kind + ", errors=" + errors.size() + "]";
    }
}
