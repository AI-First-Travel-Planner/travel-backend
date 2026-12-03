package com.aitravelplanner.trip.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Lưu một kết quả tìm kiếm của nhà cung cấp thành điểm đến.
 *
 * @param providerRef {@code providerRef} của kết quả tìm kiếm
 * @param query       chữ để máy chủ geocode lại (tên hoặc tên đầy đủ của kết quả đã chọn)
 */
public record CreateDestinationRequest(
        @NotBlank @Size(max = 255) String providerRef,
        @NotBlank @Size(min = 2, max = 100) String query
) {
}
