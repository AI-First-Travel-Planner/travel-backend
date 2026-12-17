package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.application.SharedTripMapper.SharedTrip;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** {@code SharedTripSummary} ({@code community-api.md} §3.5): {@code SharedTrip} bỏ {@code itinerary}. */
public record SharedTripSummaryResponse(UUID id, ProfileSummaryResponse author, boolean isMine, String level,
                                        String caption, List<SharedTripResponse.Destination> destinations,
                                        int dayCount, int activityCount, Integer travelerCount, LocalDate startDate,
                                        LocalDate endDate, SharedTripResponse.Cost costEstimate,
                                        List<SharedTripResponse.StopCount> stopCountsByType, int likeCount,
                                        int commentCount, int saveCount, boolean isLiked, boolean isSaved,
                                        UUID copiedTripId, Instant publishedAt, Instant updatedAt) {

    public static SharedTripSummaryResponse from(SharedTrip t) {
        SharedTripResponse full = SharedTripResponse.from(t);
        return new SharedTripSummaryResponse(full.id(), full.author(), full.isMine(), full.level(), full.caption(),
                full.destinations(), full.dayCount(), full.activityCount(), full.travelerCount(), full.startDate(),
                full.endDate(), full.costEstimate(), full.stopCountsByType(), full.likeCount(), full.commentCount(),
                full.saveCount(), full.isLiked(), full.isSaved(), full.copiedTripId(), full.publishedAt(),
                full.updatedAt());
    }
}
