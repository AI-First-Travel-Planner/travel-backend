package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.domain.TripMemory;
import com.aitravelplanner.media.domain.MediaRef;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** {@code TripMemory} ({@code community-api.md} v0.6 §3.17). Mọi khoá luôn có mặt, kể cả khi {@code null}. */
public record TripMemoryResponse(UUID id, MediaRef photo, String source, UUID checkInId, String placeName,
                                 LocalDate visitedOn, ProfileSummaryResponse createdBy, Instant createdAt) {

    public static TripMemoryResponse from(TripMemory m) {
        return new TripMemoryResponse(m.id(), m.photo(), m.source(), m.checkInId(), m.placeName(), m.visitedOn(),
                ProfileSummaryResponse.from(m.createdBy()), m.createdAt());
    }
}
