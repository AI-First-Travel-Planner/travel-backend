package com.aitravelplanner.trip.domain;

import java.util.UUID;

/**
 * Một điểm đến trong danh mục lúc ra mắt ({@code trip-api.md} §3.1). {@code code} là khoá kỹ thuật snake_case.
 *
 * @param coordinates toạ độ trung tâm, {@code null} khi chưa có
 */
public record Destination(UUID id, String code, String name, String timezone, Coordinates coordinates) {

    public record Coordinates(double lat, double lng) {
    }

    public Destination(UUID id, String code, String name, String timezone) {
        this(id, code, name, timezone, null);
    }
}
