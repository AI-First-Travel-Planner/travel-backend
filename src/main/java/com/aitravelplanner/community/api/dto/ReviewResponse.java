package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.application.PlaceReviewService.Review;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/** {@code Review} ({@code community-api.md} §3.10). */
public record ReviewResponse(UUID id, UUID placeId, ProfileSummaryResponse author, int stars, String content,
                             @JsonProperty("isMine") boolean isMine, Instant createdAt, Instant updatedAt) {

    public static ReviewResponse from(Review r) {
        return new ReviewResponse(r.id(), r.placeId(), ProfileSummaryResponse.from(r.author()), r.stars(),
                r.content(), r.isMine(), r.createdAt(), r.updatedAt());
    }

    /** {@code DELETE …/reviews/me}: {@code { deletedAt }}. */
    public record Deleted(Instant deletedAt) {
    }
}
