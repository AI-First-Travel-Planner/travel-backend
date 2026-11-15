package com.aitravelplanner.trip.api.dto;

import java.time.Instant;
import java.util.UUID;

/** Response {@code DELETE /trip/trips/{tripId}} ({@code trip-api.md} §2.6). {@code deletedAt} không được lưu. */
public record TripDeletedResponse(UUID id, Instant deletedAt) {
}
