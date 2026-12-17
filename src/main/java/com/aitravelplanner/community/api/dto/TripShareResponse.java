package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.application.TripShareService.TripShare;

import java.time.Instant;
import java.util.UUID;

/** {@code TripShare} ({@code community-api.md} §3.3). Mọi khoá luôn có mặt, kể cả khi {@code null}. */
public record TripShareResponse(UUID tripId, UUID sharedTripId, String level, String linkToken, String linkUrl,
                                boolean showDates, boolean showCost, String caption, Instant publishedAt,
                                Instant updatedAt) {

    public static TripShareResponse from(TripShare s) {
        return new TripShareResponse(s.tripId(), s.sharedTripId(), s.level().value(), s.linkToken(), s.linkUrl(),
                s.showDates(), s.showCost(), s.caption(), s.publishedAt(), s.updatedAt());
    }
}
