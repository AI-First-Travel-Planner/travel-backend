package com.aitravelplanner.trip.api.dto;

import com.aitravelplanner.trip.domain.PlaceSyncStatus;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Kết quả tìm điểm đến.
 *
 * @param provider          nguồn tìm kiếm: {@code mapbox} · {@code photon} (OpenStreetMap) — để ghi nguồn đúng
 * @param providerAvailable {@code false}: nhà cung cấp geocoding lỗi, chỉ có kết quả đã lưu trong hệ thống
 */
public record DestinationSearchResponse(String query, String provider, boolean providerAvailable, List<Item> results) {

    /**
     * {@code source = "local"}: đã lưu, dùng {@code destinationId} tạo chuyến ngay.
     * {@code source = "provider"}: chưa lưu ({@code destinationId = null}) — gọi {@code POST /destinations} với
     * {@code providerRef}. Kết quả provider chỉ để hiển thị, client không được lưu (điều khoản Mapbox).
     */
    public record Item(String source, UUID destinationId, String providerRef, String name, String fullName,
                       String region, BigDecimal latitude, BigDecimal longitude, PlaceSyncStatus placeSyncStatus,
                       Long placeCount, ImageResponse image) {
    }
}
