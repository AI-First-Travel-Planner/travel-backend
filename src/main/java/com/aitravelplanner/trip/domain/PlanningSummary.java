package com.aitravelplanner.trip.domain;

import java.util.UUID;

/**
 * Lượt tạo phương án gần nhất chưa kết thúc vòng đời của chuyến đi ({@code trip-api.md} §3.4 {@code PlanningSummary}).
 *
 * @param jobStatus {@code queued} · {@code running} · {@code succeeded}
 */
public record PlanningSummary(UUID jobId, String jobStatus, boolean optionsPending) {
}
