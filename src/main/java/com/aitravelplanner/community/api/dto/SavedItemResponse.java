package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.application.SavedCheckInService;
import com.aitravelplanner.community.application.SavedListService;
import com.aitravelplanner.community.application.SavedPlaceService.SavedPlace;
import com.aitravelplanner.community.application.SavedTripService;
import com.aitravelplanner.place.api.dto.PlaceResponse;

import java.time.Instant;

/**
 * {@code SavedItem} ({@code community-api.md} §3.9): {@code note} chỉ với {@code place}; đúng một trong {@code place},
 * {@code sharedTrip}, {@code checkIn} khác {@code null}.
 */
public record SavedItemResponse(String kind, Instant savedAt, String note, PlaceResponse place,
                                SharedTripSummaryResponse sharedTrip, CheckInResponse checkIn) {

    public static final String KIND_PLACE = "place";
    public static final String KIND_SHARED_TRIP = "shared_trip";

    public static SavedItemResponse of(SavedPlace s) {
        return new SavedItemResponse(KIND_PLACE, s.savedAt(), s.note(), PlaceResponse.from(s.place()), null, null);
    }

    public static SavedItemResponse of(SavedTripService.Saved s) {
        return new SavedItemResponse(KIND_SHARED_TRIP, s.savedAt(), null, null,
                SharedTripSummaryResponse.from(s.sharedTrip()), null);
    }

    public static SavedItemResponse of(SavedCheckInService.Saved s) {
        return new SavedItemResponse(SavedListService.KIND_CHECK_IN, s.savedAt(), null, null, null,
                CheckInResponse.from(s.checkIn()));
    }

    public static SavedItemResponse of(SavedListService.Item i) {
        return new SavedItemResponse(i.kind(), i.savedAt(), i.note(),
                i.place() == null ? null : PlaceResponse.from(i.place()),
                i.sharedTrip() == null ? null : SharedTripSummaryResponse.from(i.sharedTrip()),
                i.checkIn() == null ? null : CheckInResponse.from(i.checkIn()));
    }

    /** {@code DELETE …/saved/…}: {@code { isSaved: false }}. */
    public record Unsaved(boolean isSaved) {
        public static final Unsaved INSTANCE = new Unsaved(false);
    }
}
