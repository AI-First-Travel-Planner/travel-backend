package com.aitravelplanner.itinerary.api.dto;

import java.util.List;
import java.util.UUID;

/** API-34. {@code distanceMeters}: đường chim bay (PostGIS). */
public record NearbySuggestionsResponse(List<Suggestion> suggestions) {

    public record Suggestion(UUID placeId, String reason, Integer distanceMeters) {
    }
}
