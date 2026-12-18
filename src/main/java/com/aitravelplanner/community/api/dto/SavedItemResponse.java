package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.application.SavedPlaceService.SavedPlace;
import com.aitravelplanner.community.application.SavedTripService;
import com.aitravelplanner.place.api.dto.PlaceResponse;

import java.time.Instant;

/**
 * {@code SavedItem} ({@code community-api.md} §3.9): {@code note} chỉ với {@code place}; đúng một trong {@code place},
 * {@code sharedTrip} khác {@code null}.
 */
public record SavedItemResponse(String kind, Instant savedAt, String note, PlaceResponse place,
                                SharedTripSummaryResponse sharedTrip) {

    public static final String KIND_PLACE = "place";
    public static final String KIND_SHARED_TRIP = "shared_trip";

    public static SavedItemResponse of(SavedPlace s) {
        return new SavedItemResponse(KIND_PLACE, s.savedAt(), s.note(), PlaceResponse.from(s.place()), null);
    }

    public static SavedItemResponse of(SavedTripService.Saved s) {
        return new SavedItemResponse(KIND_SHARED_TRIP, s.savedAt(), null, null,
                SharedTripSummaryResponse.from(s.sharedTrip()));
    }

    /** {@code DELETE …/saved/…}: {@code { isSaved: false }}. */
    public record Unsaved(boolean isSaved) {
        public static final Unsaved INSTANCE = new Unsaved(false);
    }
}
