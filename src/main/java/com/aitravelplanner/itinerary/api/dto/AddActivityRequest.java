package com.aitravelplanner.itinerary.api.dto;

import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.itinerary.application.ItineraryAddService;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Body {@code POST …/itinerary/activities} ({@code itinerary-api.md} §2.11). Giữ nguyên JSON để trường thiếu hoặc sai kiểu
 * trả {@code 422 COMMON_VALIDATION_FAILED} tại đúng trường. Ngày, giờ nhận dạng chuỗi, {@link ItineraryAddService} kiểm và
 * trả mã riêng. Mới nhận {@code source = catalog} (TASK-169); {@code custom} bỏ qua.
 */
public record AddActivityRequest(JsonNode body) {

    private static final String CATALOG = "catalog";

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public AddActivityRequest {
    }

    /** Dạng dữ liệu sai ⇒ {@code 422 COMMON_VALIDATION_FAILED}, gom mọi trường sai. */
    public ItineraryAddService.NewPlace toNewPlace() {
        List<FieldErrorItem> errors = new ArrayList<>();
        Integer version = integer("itineraryVersion");
        if (version == null) {
            errors.add(error("itineraryVersion", "Thiếu hoặc không phải số nguyên"));
        }
        if (!CATALOG.equals(body.path("source").asText())) {
            errors.add(error("source", "Chưa hỗ trợ nguồn này"));
        }
        UUID placeId = uuid("placeId");
        if (placeId == null) {
            errors.add(error("placeId", "Thiếu hoặc sai định dạng"));
        }
        if (!body.hasNonNull("date")) {
            errors.add(error("date", "Bắt buộc"));
        }
        Integer minutes = integer("durationMinutes");
        if (minutes == null && body.hasNonNull("durationMinutes")) {
            errors.add(error("durationMinutes", "Không phải số nguyên"));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        return new ItineraryAddService.NewPlace(version, placeId, body.get("date").asText(),
                body.hasNonNull("startTime") ? body.get("startTime").asText() : null, minutes);
    }

    private Integer integer(String field) {
        JsonNode n = body.path(field);
        return n.isIntegralNumber() && n.canConvertToInt() ? n.intValue() : null;
    }

    private UUID uuid(String field) {
        try {
            return UUID.fromString(body.path(field).asText());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static FieldErrorItem error(String field, String message) {
        return new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(), message);
    }
}
