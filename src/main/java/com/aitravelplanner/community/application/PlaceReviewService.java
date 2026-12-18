package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.persistence.PlaceReviewRepository;
import com.aitravelplanner.community.persistence.PlaceReviewRepository.Row;
import com.aitravelplanner.place.application.PlaceService;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Viết, sửa, xoá đánh giá địa điểm của mình ({@code community-api.md} v0.1.2 §2.11, TASK-064). Không ghi vào
 * {@code place}: điểm cộng đồng tách khỏi {@code Place.rating}. Log chỉ id, không log nội dung.
 */
@Service
public class PlaceReviewService {

    private static final Logger log = LoggerFactory.getLogger(PlaceReviewService.class);
    private static final int CONTENT_MAX = 1000;
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    private final PlaceService places;
    private final PlaceReviewRepository reviews;
    private final CommunityAccess access;
    private final TransactionTemplate tx;

    public PlaceReviewService(PlaceService places, PlaceReviewRepository reviews, CommunityAccess access,
                              TransactionTemplate tx) {
        this.places = places;
        this.reviews = reviews;
        this.access = access;
        this.tx = tx;
    }

    /**
     * FR-T064-1, 2: nơi đang dùng (không ⇒ {@code 404}); {@code stars} số nguyên JSON 1–5; {@code content} cắt
     * khoảng trắng, ≤ 1000, rỗng hoặc vắng ⇒ {@code null}. Tạo ⇒ {@code created = true}.
     */
    public Written write(AccountRef viewer, String rawPlaceId, JsonNode rawStars, String rawContent) {
        UUID placeId = parse(rawPlaceId);
        List<FieldErrorItem> errors = new ArrayList<>();
        int stars = 0;
        if (rawStars == null || !rawStars.isIntegralNumber() || !rawStars.canConvertToInt()
                || rawStars.intValue() < 1 || rawStars.intValue() > 5) {
            errors.add(fieldError("stars"));
        } else {
            stars = rawStars.intValue();
        }
        String content = rawContent == null ? null : rawContent.strip();
        if (content != null && content.isEmpty()) {
            content = null;
        }
        if (content != null && (content.codePointCount(0, content.length()) > CONTENT_MAX
                || content.indexOf('\u0000') >= 0)) {
            errors.add(fieldError("content"));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        if (places.activePlace(placeId).isEmpty()) {
            throw new ApiException(ErrorCode.COMMUNITY_PLACE_NOT_FOUND);
        }
        int validStars = stars;
        String validContent = content;
        PlaceReviewRepository.Upserted saved;
        try {
            saved = tx.execute(s -> reviews.upsert(UuidV7.next(), viewer.id(), placeId, validStars, validContent,
                    Instant.now().truncatedTo(ChronoUnit.MILLIS)));
        } catch (DataIntegrityViolationException e) {
            if (!(e.getMostSpecificCause() instanceof SQLException sql)
                    || !FOREIGN_KEY_VIOLATION.equals(sql.getSQLState())) {
                throw e;
            }
            // Nơi có trong nguồn địa điểm nhưng chưa nạp vào bảng place (chạy mock).
            throw new ApiException(ErrorCode.COMMUNITY_PLACE_NOT_FOUND);
        }
        log.info("place review {} placeId={} reviewId={}", saved.created() ? "created" : "replaced", placeId,
                saved.row().id());
        return new Written(toReview(saved.row(), viewer.id()), saved.created());
    }

    /**
     * FR-T064-3: nơi không có hoặc ngừng dùng ⇒ {@code 404 COMMUNITY_PLACE_NOT_FOUND} (mọi endpoint §2.11), kiểm trước
     * khi xoá; chưa có đánh giá ⇒ {@code 404 COMMUNITY_REVIEW_NOT_FOUND}.
     */
    public Instant delete(AccountRef viewer, String rawPlaceId) {
        UUID placeId = parse(rawPlaceId);
        if (places.activePlace(placeId).isEmpty()) {
            throw new ApiException(ErrorCode.COMMUNITY_PLACE_NOT_FOUND);
        }
        boolean removed = Boolean.TRUE.equals(tx.execute(s -> reviews.delete(viewer.id(), placeId)));
        if (!removed) {
            throw new ApiException(ErrorCode.COMMUNITY_REVIEW_NOT_FOUND);
        }
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    /** {@code Review} (§3.10) của một dòng; tác giả theo hồ sơ cộng đồng nhìn từ {@code viewer}. */
    Review toReview(Row r, UUID viewer) {
        ProfileSummary author = access.summaries(List.of(r.accountId()), viewer).get(r.accountId());
        return toReview(r, author, viewer);
    }

    static Review toReview(Row r, ProfileSummary author, UUID viewer) {
        return new Review(r.id(), r.placeId(), author, r.stars(), r.content(), r.accountId().equals(viewer),
                r.createdAt(), r.updatedAt());
    }

    private static UUID parse(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(ErrorCode.COMMUNITY_PLACE_NOT_FOUND);
        }
    }

    private static FieldErrorItem fieldError(String field) {
        return new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(),
                ErrorCode.COMMON_VALIDATION_FAILED.messageVi());
    }

    public record Review(UUID id, UUID placeId, ProfileSummary author, int stars, String content, boolean isMine,
                         Instant createdAt, Instant updatedAt) {
    }

    public record Written(Review review, boolean created) {
    }
}
