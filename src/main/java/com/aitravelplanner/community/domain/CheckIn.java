package com.aitravelplanner.community.domain;

import com.aitravelplanner.media.domain.MediaRef;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** {@code CheckIn} ({@code community-api.md} v0.3 §3.14) như một người xem cụ thể thấy. */
public record CheckIn(UUID id, ProfileSummary author, boolean isMine, PlaceRef place, List<MediaRef> photos,
                      String story, FourRatings ratings, Long costVnd, CheckInVisibility visibility,
                      boolean isVerified, LocalDate visitedOn, int likeCount, int commentCount, int saveCount,
                      boolean isLiked, boolean isSaved, int version, Instant createdAt, Instant updatedAt) {

    public record PlaceRef(UUID placeId, String name, String type, String address, UUID destinationId,
                           String destinationName) {
    }

    /** Chỉ id: lời kể không vào nhật ký. */
    @Override
    public String toString() {
        return "CheckIn[id=" + id + "]";
    }
}
