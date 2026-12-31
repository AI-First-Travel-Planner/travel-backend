package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.domain.CheckIn;
import com.aitravelplanner.community.domain.FourRatings;
import com.aitravelplanner.media.domain.MediaRef;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** {@code CheckIn} ({@code community-api.md} v0.6 §3.14). Mọi khoá luôn có mặt, kể cả khi {@code null}. */
public record CheckInResponse(UUID id, ProfileSummaryResponse author, boolean isMine, CheckIn.PlaceRef place,
                              List<MediaRef> photos, String story, Ratings ratings, Long costVnd,
                              String visibility, boolean isVerified, LocalDate visitedOn, int likeCount,
                              int commentCount, int saveCount, boolean isLiked, boolean isSaved, int version,
                              Instant createdAt, Instant updatedAt, UUID tripId) {

    public static CheckInResponse from(CheckIn c) {
        return new CheckInResponse(c.id(), ProfileSummaryResponse.from(c.author()), c.isMine(), c.place(), c.photos(),
                c.story(), Ratings.from(c.ratings()), c.costVnd(), c.visibility().value(), c.isVerified(),
                c.visitedOn(), c.likeCount(), c.commentCount(), c.saveCount(), c.isLiked(), c.isSaved(), c.version(),
                c.createdAt(), c.updatedAt(), c.tripId());
    }

    /** {@code FourRatings} (§3.15); không chấm mặt nào ⇒ {@code null}. */
    public record Ratings(Integer food, Integer price, Integer space, Integer service) {

        static Ratings from(FourRatings r) {
            return r == null || r.isEmpty() ? null : new Ratings(r.food(), r.price(), r.space(), r.service());
        }
    }

    /** {@code DELETE …/posts/{postId}}: {@code { deletedAt }}. */
    public record Deleted(Instant deletedAt) {
    }
}
