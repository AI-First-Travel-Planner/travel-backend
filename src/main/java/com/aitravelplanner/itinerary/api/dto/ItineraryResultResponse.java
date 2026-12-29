package com.aitravelplanner.itinerary.api.dto;

import com.aitravelplanner.itinerary.application.ItineraryAddService;

import java.util.List;
import java.util.UUID;

/** {@code ItineraryResult} của {@code itinerary-api.md} §3.13. */
public record ItineraryResultResponse(ItineraryResponse itinerary, List<UUID> changedActivityIds,
                                      UUID unscheduledSuggestionId) {

    public static ItineraryResultResponse from(ItineraryAddService.Added a) {
        return new ItineraryResultResponse(ItineraryResponse.from(a.itinerary()),
                a.activityId() == null ? List.of() : List.of(a.activityId()), a.suggestionId());
    }
}
