package com.aitravelplanner.social.application;

import com.aitravelplanner.social.persistence.ReviewEntity;
import com.aitravelplanner.social.persistence.ReviewRepository;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ReviewService {
    private final ReviewRepository reviewRepository;

    @Transactional
    public ReviewEntity createReview(UUID accountId, UUID placeId, BigDecimal rating, String content) {
        if (accountId == null || placeId == null || rating == null || rating.compareTo(BigDecimal.ZERO) < 0)
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
        if (hasReviewed(accountId, placeId))
            throw new ApiException(ErrorCode.DUPLICATE_REVIEW);
        
        ReviewEntity review = ReviewEntity.builder()
            .id(UUID.randomUUID())
            .accountId(accountId)
            .placeId(placeId)
            .rating(rating)
            .content(content)
            .createdAt(LocalDateTime.now())
            .updatedAt(LocalDateTime.now())
            .build();
        return reviewRepository.save(review);
    }

    @Transactional(readOnly = true)
    public ReviewEntity getReview(UUID id) {
        return reviewRepository.findById(id)
            .orElseThrow(() -> new ApiException(ErrorCode.REVIEW_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public Page<ReviewEntity> getPlaceReviews(UUID placeId, Pageable pageable) {
        return reviewRepository.findByPlaceIdOrderByCreatedAtDesc(placeId, pageable);
    }

    @Transactional
    public ReviewEntity updateReview(UUID id, UUID accountId, BigDecimal rating, String content) {
        ReviewEntity review = getReview(id);
        if (!review.getAccountId().equals(accountId))
            throw new ApiException(ErrorCode.UNAUTHORIZED);
        if (rating != null && rating.compareTo(BigDecimal.ZERO) >= 0) review.setRating(rating);
        if (content != null) review.setContent(content);
        review.setUpdatedAt(LocalDateTime.now());
        return reviewRepository.save(review);
    }

    @Transactional
    public void deleteReview(UUID id, UUID accountId) {
        ReviewEntity review = getReview(id);
        if (!review.getAccountId().equals(accountId))
            throw new ApiException(ErrorCode.UNAUTHORIZED);
        reviewRepository.delete(review);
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
}