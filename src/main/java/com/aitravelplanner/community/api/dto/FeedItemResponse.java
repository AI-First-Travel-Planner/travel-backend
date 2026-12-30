package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.application.CommunityFeedService;
import com.aitravelplanner.community.domain.CheckIn;
import com.aitravelplanner.community.domain.PostKind;
import com.aitravelplanner.community.application.SharedTripMapper.SharedTrip;

/** {@code FeedItem} ({@code community-api.md} §3.8). Đúng một trong hai bài khác {@code null}, theo {@code kind}. */
public record FeedItemResponse(String kind, SharedTripSummaryResponse sharedTrip, CheckInResponse checkIn) {

    public static FeedItemResponse of(CommunityFeedService.Item i) {
        return i.sharedTrip() != null ? of(i.sharedTrip()) : of(i.checkIn());
    }

    public static FeedItemResponse of(SharedTrip t) {
        return new FeedItemResponse(PostKind.SHARED_TRIP.value(), SharedTripSummaryResponse.from(t), null);
    }

    public static FeedItemResponse of(CheckIn c) {
        return new FeedItemResponse(PostKind.CHECK_IN.value(), null, CheckInResponse.from(c));
    }
}
