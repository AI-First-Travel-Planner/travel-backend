package com.aitravelplanner.community.api.dto;

import com.fasterxml.jackson.databind.JsonNode;

/** Body {@code PUT /community/posts/{postId}/trip} ({@code community-api.md} v0.6 §2.12). */
public record AttachTripRequest(JsonNode tripId) {
}
