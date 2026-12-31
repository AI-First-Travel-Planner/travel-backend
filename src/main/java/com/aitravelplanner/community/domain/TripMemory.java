package com.aitravelplanner.community.domain;

import com.aitravelplanner.media.domain.MediaRef;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * {@code TripMemory} ({@code community-api.md} v0.6 §3.17): một ảnh trong Kỷ niệm của chuyến.
 *
 * @param checkInId {@code null} khi người xem không mở được bài
 */
public record TripMemory(UUID id, MediaRef photo, String source, UUID checkInId, String placeName,
                         LocalDate visitedOn, ProfileSummary createdBy, Instant createdAt) {

    public static final String SOURCE_CHECK_IN = "checkin";

    /** Chỉ id. */
    @Override
    public String toString() {
        return "TripMemory[id=" + id + "]";
    }
}
