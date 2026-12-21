package com.aitravelplanner.itinerary.api.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Body của xem trước sắp lại ({@code itinerary-api.md} §2.10); {@code goal} chỉ nhận {@code less_travel_time}. */
public record OptimizationRequest(@NotNull Integer version,
                                  @NotNull @Pattern(regexp = OptimizationRequest.LESS_TRAVEL_TIME) String goal) {

    public static final String LESS_TRAVEL_TIME = "less_travel_time";

    /** Giá trị sai kiểu đi qua Bean Validation để trả 422, kể cả kiểu Jackson có thể tự ép. */
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static OptimizationRequest fromJson(JsonNode body) {
        JsonNode version = body.path("version");
        JsonNode goal = body.path("goal");
        return new OptimizationRequest(
                version.isIntegralNumber() && version.canConvertToInt() ? version.intValue() : null,
                goal.isTextual() ? goal.textValue() : null);
    }
}
