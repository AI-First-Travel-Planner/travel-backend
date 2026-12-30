package com.aitravelplanner.community.api.dto;

import com.fasterxml.jackson.databind.JsonNode;

/** Body {@code POST /community/checkin/place-suggestions} ({@code community-api.md} v0.3 §2.12). */
public record PlaceSuggestionsRequest(JsonNode location, JsonNode q, JsonNode limit) {

    /** Vị trí, từ khoá không vào nhật ký. */
    @Override
    public String toString() {
        return "PlaceSuggestionsRequest[]";
    }
}
