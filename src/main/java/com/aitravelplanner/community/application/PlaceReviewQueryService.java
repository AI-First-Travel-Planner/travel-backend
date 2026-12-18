package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.application.PlaceReviewService.Review;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.persistence.PlaceReviewRepository;
import com.aitravelplanner.community.persistence.PlaceReviewRepository.Row;
import com.aitravelplanner.community.persistence.PlaceReviewRepository.Totals;
import com.aitravelplanner.community.persistence.SharedTripRepository.Page;
import com.aitravelplanner.place.application.PlaceService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Đọc đánh giá, điểm chung của nơi ({@code community-api.md} v0.1.2 §2.11, §3.11, TASK-065). Điểm tính lúc đọc, lọc
 * theo chặn của người xem (R-12.1) nên hai người có thể thấy số khác nhau. Không đụng {@code Place.rating}.
 */
@Service
public class PlaceReviewQueryService {

    private final PlaceService places;
    private final PlaceReviewRepository reviews;
    private final CommunityAccess access;
    private final TransactionTemplate tx;

    public PlaceReviewQueryService(PlaceService places, PlaceReviewRepository reviews, CommunityAccess access,
                                   TransactionTemplate tx) {
        this.places = places;
        this.reviews = reviews;
        this.access = access;
        this.tx = tx;
    }

    /** FR-T065-2: mới trước, bỏ tác giả chặn hai chiều. */
    public ReviewPage list(AccountRef viewer, String rawPlaceId, int limit, int offset) {
        UUID placeId = activePlace(rawPlaceId);
        return tx.execute(s -> {
            Page<Row> page = reviews.page(placeId, viewer.id(), limit, offset);
            Map<UUID, ProfileSummary> authors = access.summaries(
                    page.items().stream().map(Row::accountId).distinct().toList(), viewer.id());
            List<Review> items = page.items().stream()
                    .map(r -> PlaceReviewService.toReview(r, authors.get(r.accountId()), viewer.id())).toList();
            return new ReviewPage(items, limit, offset, page.total());
        });
    }

    /** FR-T065-3: {@code averageStars} làm tròn 1 chữ số {@code HALF_UP}, {@code null} khi chưa có đánh giá. */
    public Summary summary(AccountRef viewer, String rawPlaceId) {
        UUID placeId = activePlace(rawPlaceId);
        return tx.execute(s -> {
            Totals totals = reviews.totals(placeId, viewer.id());
            BigDecimal average = totals.count() == 0 ? null : BigDecimal.valueOf(totals.starSum())
                    .divide(BigDecimal.valueOf(totals.count()), 1, RoundingMode.HALF_UP);
            Review mine = reviews.find(viewer.id(), placeId)
                    .map(r -> PlaceReviewService.toReview(r,
                            access.summaries(List.of(r.accountId()), viewer.id()).get(r.accountId()), viewer.id()))
                    .orElse(null);
            return new Summary(placeId, totals.count(), average, mine);
        });
    }

    /** FR-T065-1: không có, ngừng dùng, sai dạng ⇒ {@code 404 COMMUNITY_PLACE_NOT_FOUND}. */
    UUID activePlace(String rawPlaceId) {
        UUID placeId;
        try {
            placeId = UUID.fromString(rawPlaceId);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(ErrorCode.COMMUNITY_PLACE_NOT_FOUND);
        }
        if (places.activePlace(placeId).isEmpty()) {
            throw new ApiException(ErrorCode.COMMUNITY_PLACE_NOT_FOUND);
        }
        return placeId;
    }

    public record ReviewPage(List<Review> items, int limit, int offset, long total) {
    }

    public record Summary(UUID placeId, long count, BigDecimal averageStars, Review myReview) {
    }
}
