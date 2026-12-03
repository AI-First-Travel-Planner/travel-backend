package com.aitravelplanner.trip.api.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Tiêu chí gợi ý điểm đến. Mọi field tuỳ chọn. Vị trí gửi trong body (không nằm trên URL ⇒ không vào access log),
 * chỉ dùng để tính khoảng cách trong lần gọi này.
 *
 * @param budget        VND cho cả chuyến; bỏ trống ⇒ không xét ngân sách
 * @param days          mặc định 1
 * @param people        mặc định 1
 * @param interests     danh mục AC-F07.6: food · nature · beach · culture_history · shopping · entertainment ·
 *                      photography · relaxation
 * @param maxDistanceKm chỉ dùng được khi có vị trí
 * @param limit         mặc định 5
 */
public record SuggestDestinationsRequest(
        @DecimalMin("-90") @DecimalMax("90") Double latitude,
        @DecimalMin("-180") @DecimalMax("180") Double longitude,
        @Min(0) Long budget,
        @Min(1) @Max(14) Integer days,
        @Min(1) @Max(50) Integer people,
        @Size(max = 10) List<@Size(max = 50) String> interests,
        @Positive Double maxDistanceKm,
        @Min(1) @Max(20) Integer limit
) {
}
