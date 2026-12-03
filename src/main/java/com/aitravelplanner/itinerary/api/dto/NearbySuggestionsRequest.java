package com.aitravelplanner.itinerary.api.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * API-34. Toạ độ chỉ dùng trong request này. {@code radiusMeters}: 1..50000, mặc định 1500.
 * {@code tripId}: chỉ gợi ý địa điểm thuộc điểm đến của chuyến. {@code context}: nhận nhưng chưa diễn giải
 * (cần AI — chưa có), không lưu.
 */
public record NearbySuggestionsRequest(
        @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude,
        @Min(1) @Max(50000) Integer radiusMeters,
        @Size(max = 500) String context,
        UUID tripId
) {}
