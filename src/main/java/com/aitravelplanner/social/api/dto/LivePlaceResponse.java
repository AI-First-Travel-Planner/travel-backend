package com.aitravelplanner.social.api.dto;

import java.util.List;
import java.util.UUID;

/**
 * API-33. {@code distanceMeters}: khoảng cách đường chim bay (PostGIS), không phải quãng đường đi.
 * {@code estimatedCost}: VND/người, null = chưa biết giá.
 */
public record LivePlaceResponse(List<Item> items) {

    public record Item(UUID placeId, String name, Integer distanceMeters, Long estimatedCost) {
    }
}
