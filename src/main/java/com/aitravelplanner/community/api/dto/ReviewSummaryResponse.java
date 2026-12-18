package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.application.PlaceReviewQueryService.Summary;

import java.math.BigDecimal;
import java.util.UUID;

/** {@code ReviewSummary} ({@code community-api.md} §3.11). */
public record ReviewSummaryResponse(UUID placeId, long count, BigDecimal averageStars, ReviewResponse myReview) {

    public static ReviewSummaryResponse from(Summary s) {
        return new ReviewSummaryResponse(s.placeId(), s.count(), s.averageStars(),
                s.myReview() == null ? null : ReviewResponse.from(s.myReview()));
    }
}
