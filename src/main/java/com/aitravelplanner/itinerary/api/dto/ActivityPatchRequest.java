package com.aitravelplanner.itinerary.api.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;

/** Body của PATCH đánh dấu cố định ({@code itinerary-api.md} §2.9). */
public record PinRequest(@NotNull Integer version, @NotNull Boolean isPinned) {

    /** Giá trị sai kiểu đi qua Bean Validation để trả 422, kể cả kiểu Jackson có thể tự ép. */
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static PinRequest fromJson(JsonNode body) {
        JsonNode version = body.path("version");
        JsonNode isPinned = body.path("isPinned");
        return new PinRequest(
                version.isIntegralNumber() && version.canConvertToInt() ? version.intValue() : null,
                isPinned.isBoolean() ? isPinned.booleanValue() : null);
    }
}
