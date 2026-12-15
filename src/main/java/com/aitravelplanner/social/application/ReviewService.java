package com.aitravelplanner.social.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.social.persistence.ReviewEntity;
import com.aitravelplanner.social.persistence.ReviewRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** Đánh giá địa điểm: mỗi tài khoản một đánh giá cho mỗi địa điểm, điểm từ 1 đến 5. */
@Service
public class ReviewService {

    private static final BigDecimal MIN_RATING = BigDecimal.ONE;
    private static final BigDecimal MAX_RATING = BigDecimal.valueOf(5);

    private final ReviewRepository reviewRepository;

    public ReviewService(ReviewRepository reviewRepository) {
        this.reviewRepository = reviewRepository;
    }

    /**
     * Ghi đánh giá. Trùng (đã đánh giá địa điểm này) ⇒ {@code DUPLICATE_REVIEW}, kể cả khi hai yêu cầu đua nhau: chỉ mục
     * duy nhất {@code (account_id, place_id)} chặn ở CSDL và lỗi ràng buộc được đổi thành {@code 409}, không phải 500.
     */
    @Transactional
    public ReviewEntity createReview(UUID accountId, UUID placeId, BigDecimal rating, String content) {
        if (accountId == null || placeId == null) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
        }
        requireValidRating(rating);
        requireValidContent(content);
        if (hasReviewed(accountId, placeId)) {
            throw new ApiException(ErrorCode.DUPLICATE_REVIEW);
        }
        LocalDateTime now = LocalDateTime.now();
        try {
            return reviewRepository.saveAndFlush(ReviewEntity.builder()
                    .id(UuidV7.next())
                    .accountId(accountId)
                    .placeId(placeId)
                    .rating(rating)
                    .content(content.trim())
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(ErrorCode.DUPLICATE_REVIEW);
        }
    }

    @Transactional(readOnly = true)
    public ReviewEntity getReview(UUID id) {
        return reviewRepository.findById(id)
                .orElseThrow(() -> new ApiException(ErrorCode.REVIEW_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public Page<ReviewEntity> getPlaceReviews(UUID placeId, Pageable pageable) {
        return reviewRepository.findByPlace(placeId, pageable);
    }

    /**
     * Sửa đánh giá của chính mình trên đúng địa điểm {@code placeId}. Không có / sai địa điểm ⇒ {@code
     * REVIEW_NOT_FOUND}; của người khác ⇒ {@code UNAUTHORIZED}.
     */
    @Transactional
    public ReviewEntity updateReview(UUID placeId, UUID id, UUID accountId, BigDecimal rating, String content) {
        ReviewEntity review = ownedReview(placeId, id, accountId);
        requireValidRating(rating);
        requireValidContent(content);
        review.setRating(rating);
        review.setContent(content.trim());
        review.setUpdatedAt(LocalDateTime.now());
        return reviewRepository.save(review);
    }

    /** Xoá đánh giá của chính mình; điểm trung bình tính từ bảng {@code review} nên tự cập nhật theo. */
    @Transactional
    public void deleteReview(UUID placeId, UUID id, UUID accountId) {
        reviewRepository.delete(ownedReview(placeId, id, accountId));
    }

    @Transactional(readOnly = true)
    public double getPlaceAverageRating(UUID placeId) {
        Double average = reviewRepository.getAverageRating(placeId);
        return average != null ? average : 0.0;
    }

    @Transactional(readOnly = true)
    public boolean hasReviewed(UUID accountId, UUID placeId) {
        return reviewRepository.findByAccountIdAndPlaceId(accountId, placeId).isPresent();
    }

    private ReviewEntity ownedReview(UUID placeId, UUID id, UUID accountId) {
        ReviewEntity review = getReview(id);
        if (!review.getPlaceId().equals(placeId)) {
            throw new ApiException(ErrorCode.REVIEW_NOT_FOUND);
        }
        if (!review.getAccountId().equals(accountId)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED);
        }
        return review;
    }

    private static void requireValidRating(BigDecimal rating) {
        if (rating == null || rating.compareTo(MIN_RATING) < 0 || rating.compareTo(MAX_RATING) > 0) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
        }
    }

    private static void requireValidContent(String content) {
        if (content == null || content.isBlank() || content.trim().length() > 2000) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
        }
    }
}
