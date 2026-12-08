package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.TransportMode;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Chặng nội thành giữa hai hoạt động liền nhau trong ngày ({@code itinerary-api.md} §3.6 {@code scope = intracity},
 * TASK-030 FR-T030-8). {@code durationMinutes}, {@code distanceMeters} {@code null} ⇒ chưa xác định.
 *
 * @param routeAvailable có đường vẽ tuyến ({@code routeStatus = available})
 */
public record IntracityLeg(UUID fromActivityId, UUID toActivityId, TransportMode transportMode,
                           Integer durationMinutes, Integer distanceMeters, boolean routeAvailable, String sourceName,
                           Instant sourceUpdatedAt) {

    public IntracityLeg {
        Objects.requireNonNull(fromActivityId, "fromActivityId");
        Objects.requireNonNull(toActivityId, "toActivityId");
        Objects.requireNonNull(transportMode, "transportMode");
        Objects.requireNonNull(sourceName, "sourceName");
    }
}
