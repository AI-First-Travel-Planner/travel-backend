package com.aitravelplanner.tour.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Một tour đang hiện ({@code tour-api.md} §3). {@code priceVnd}, {@code minutes} là {@code null} khi chưa biết.
 *
 * @param photoPlaceRefs mã nguồn của các địa điểm cho mượn ảnh, theo thứ tự
 * @param sample         dữ liệu mẫu, không phải tour đang bán
 */
public record Tour(UUID id, UUID destinationId, String name, String providerName, String providerUrl, Long priceVnd,
                   Integer minutes, List<String> includes, List<String> excludes, List<String> photoPlaceRefs,
                   boolean sample, String source, Instant updatedAt) {
}
