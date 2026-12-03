package com.aitravelplanner.itinerary.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.util.UUID;

/** API-31. {@code location} chỉ dùng trong request này — không lưu, không log. */
public record DelayAlertRequest(
        @NotNull UUID itineraryId,
        @NotNull OffsetDateTime now,
        @NotNull @Valid Location location
) {
    public record Location(@NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
                           @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude) {
    }
}
