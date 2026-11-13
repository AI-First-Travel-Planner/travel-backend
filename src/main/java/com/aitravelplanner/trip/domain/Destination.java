package com.aitravelplanner.trip.domain;

import java.util.UUID;

/** Một điểm đến trong danh mục lúc ra mắt ({@code trip-api.md} §3.1). {@code code} là khoá kỹ thuật snake_case. */
public record Destination(UUID id, String code, String name, String timezone) {
}
