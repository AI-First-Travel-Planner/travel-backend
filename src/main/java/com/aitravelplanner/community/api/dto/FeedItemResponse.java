package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.application.SharedTripMapper.SharedTrip;

/** {@code FeedItem} ({@code community-api.md} §3.8). v0.1 chỉ có {@code kind = shared_trip}. */
public record FeedItemResponse(String kind, SharedTripSummaryResponse sharedTrip) {

    public static final String KIND_SHARED_TRIP = "shared_trip";

    public static FeedItemResponse of(SharedTrip t) {
        return new FeedItemResponse(KIND_SHARED_TRIP, SharedTripSummaryResponse.from(t));
    }
}
