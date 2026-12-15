package com.aitravelplanner.social.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.social.persistence.ReviewEntity;
import com.aitravelplanner.social.persistence.ReviewRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Đánh giá địa điểm: biên điểm 1–5, trùng lặp (kể cả đua), sửa/xoá có kiểm quyền. */
class ReviewServiceTest {

    private static final UUID ME = UUID.fromString("0192f000-0000-7000-8000-0000000000a1");
    private static final UUID OTHER = UUID.fromString("0192f000-0000-7000-8000-0000000000b2");
    private static final UUID PLACE = UUID.fromString("0192f000-0000-7000-8000-00000000a001");
    private static final UUID OTHER_PLACE = UUID.fromString("0192f000-0000-7000-8000-00000000a002");
    private static final UUID REVIEW = UUID.fromString("0192f000-0000-7000-8000-0000000000d4");

    private ReviewRepository reviews;
    private ReviewService service;

    @BeforeEach
    void setUp() {
        reviews = mock(ReviewRepository.class);
        service = new ReviewService(reviews);
    }

    private static ReviewEntity review(UUID author, UUID place) {
        return ReviewEntity.builder().id(REVIEW).accountId(author).placeId(place)
                .rating(BigDecimal.valueOf(4)).content("cũ").build();
    }

    private static void assertCode(Throwable t, ErrorCode code) {
        assertThat(t).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5})
    void create_acceptsRatingsFromOneToFive(int rating) {
        when(reviews.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        ReviewEntity created = service.createReview(ME, PLACE, BigDecimal.valueOf(rating), "ok");

        assertThat(created.getRating()).isEqualByComparingTo(BigDecimal.valueOf(rating));
        assertThat(created.getAccountId()).isEqualTo(ME);
        assertThat(created.getPlaceId()).isEqualTo(PLACE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.99", "5.01", "6", "-1"})
    void create_rejectsRatingOutsideRange_andSavesNothing(String rating) {
        assertThatThrownBy(() -> service.createReview(ME, PLACE, new BigDecimal(rating), "x"))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));

        verify(reviews, never()).saveAndFlush(any());
    }

    @Test
    void create_rejectsNullRating() {
        assertThatThrownBy(() -> service.createReview(ME, PLACE, null, "x"))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));
    }

    @Test
    void create_rejectsBlankOrTooLongContent() {
        assertThatThrownBy(() -> service.createReview(ME, PLACE, BigDecimal.valueOf(5), " "))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));
        assertThatThrownBy(() -> service.createReview(ME, PLACE, BigDecimal.valueOf(5), null))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));
        assertThatThrownBy(() -> service.createReview(ME, PLACE, BigDecimal.valueOf(5), "a".repeat(2001)))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));

        verify(reviews, never()).saveAndFlush(any());
    }

    @Test
    void update_rejectsBlankContent() {
        when(reviews.findById(REVIEW)).thenReturn(Optional.of(review(ME, PLACE)));

        assertThatThrownBy(() -> service.updateReview(PLACE, REVIEW, ME, BigDecimal.valueOf(4), "   "))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));

        verify(reviews, never()).save(any());
    }

    @Test
    void create_duplicate_isConflict() {
        when(reviews.findByAccountIdAndPlaceId(ME, PLACE)).thenReturn(Optional.of(review(ME, PLACE)));

        assertThatThrownBy(() -> service.createReview(ME, PLACE, BigDecimal.valueOf(5), "x"))
                .satisfies(t -> assertCode(t, ErrorCode.DUPLICATE_REVIEW));

        verify(reviews, never()).saveAndFlush(any());
    }

    @Test
    void create_concurrentDuplicate_uniqueIndexViolation_isConflictNot500() {
        when(reviews.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("idx_review_account_place_unique"));

        assertThatThrownBy(() -> service.createReview(ME, PLACE, BigDecimal.valueOf(5), "x"))
                .satisfies(t -> assertCode(t, ErrorCode.DUPLICATE_REVIEW));
    }

    @Test
    void update_byOwner_replacesRatingAndContent() {
        when(reviews.findById(REVIEW)).thenReturn(Optional.of(review(ME, PLACE)));
        when(reviews.save(any())).thenAnswer(i -> i.getArgument(0));

        ReviewEntity updated = service.updateReview(PLACE, REVIEW, ME, BigDecimal.valueOf(2), "mới");

        assertThat(updated.getRating()).isEqualByComparingTo("2");
        assertThat(updated.getContent()).isEqualTo("mới");
    }

    @Test
    void update_byOtherUser_isForbidden_andNotSaved() {
        when(reviews.findById(REVIEW)).thenReturn(Optional.of(review(ME, PLACE)));

        assertThatThrownBy(() -> service.updateReview(PLACE, REVIEW, OTHER, BigDecimal.valueOf(1), "sửa trộm"))
                .satisfies(t -> assertCode(t, ErrorCode.UNAUTHORIZED));

        verify(reviews, never()).save(any());
    }

    @Test
    void update_withInvalidRating_isRejected_andNotSaved() {
        when(reviews.findById(REVIEW)).thenReturn(Optional.of(review(ME, PLACE)));

        assertThatThrownBy(() -> service.updateReview(PLACE, REVIEW, ME, BigDecimal.valueOf(6), "x"))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));

        verify(reviews, never()).save(any());
    }

    @Test
    void update_underAnotherPlace_isNotFound() {
        when(reviews.findById(REVIEW)).thenReturn(Optional.of(review(ME, PLACE)));

        assertThatThrownBy(() -> service.updateReview(OTHER_PLACE, REVIEW, ME, BigDecimal.valueOf(3), "x"))
                .satisfies(t -> assertCode(t, ErrorCode.REVIEW_NOT_FOUND));
    }

    @Test
    void update_missingReview_isReviewNotFound() {
        when(reviews.findById(REVIEW)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateReview(PLACE, REVIEW, ME, BigDecimal.valueOf(3), "x"))
                .satisfies(t -> assertCode(t, ErrorCode.REVIEW_NOT_FOUND));
    }

    @Test
    void delete_byOwner_deletes() {
        ReviewEntity r = review(ME, PLACE);
        when(reviews.findById(REVIEW)).thenReturn(Optional.of(r));

        service.deleteReview(PLACE, REVIEW, ME);

        verify(reviews).delete(r);
    }

    @Test
    void delete_byOtherUser_isForbidden_andNothingDeleted() {
        when(reviews.findById(REVIEW)).thenReturn(Optional.of(review(ME, PLACE)));

        assertThatThrownBy(() -> service.deleteReview(PLACE, REVIEW, OTHER))
                .satisfies(t -> assertCode(t, ErrorCode.UNAUTHORIZED));

        verify(reviews, never()).delete(any());
    }

    @Test
    void averageRating_isZeroWhenNoReviews() {
        when(reviews.getAverageRating(PLACE)).thenReturn(null);

        assertThat(service.getPlaceAverageRating(PLACE)).isZero();
    }

    @Test
    void reviewNotFound_messageDescribesReviewNotComment() {
        assertThat(ErrorCode.REVIEW_NOT_FOUND.messageVi()).contains("đánh giá").doesNotContain("bình luận");
        assertThat(ErrorCode.REVIEW_NOT_FOUND.messageEn()).containsIgnoringCase("review");
    }
}
