package com.aitravelplanner.social.api.controller;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.GlobalExceptionHandler;
import com.aitravelplanner.place.application.PlaceQueryService;
import com.aitravelplanner.social.application.ReviewService;
import com.aitravelplanner.social.application.SocialProfileService;
import com.aitravelplanner.social.persistence.ReviewEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Đánh giá địa điểm (tạo, đọc, sửa, xoá và validation/error code).
 */
class ReviewControllerTest {

    private static final UUID ACCOUNT_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000a1");
    private static final UUID PLACE_ID = UUID.fromString("0192f000-0000-7000-8000-00000000a001");
    private static final UUID REVIEW_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000d4");
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 11, 15, 10, 0);

    private ReviewService reviewService;
    private PlaceQueryService placeQueryService;
    private SocialProfileService profileService;
    private MockMvc mvc;
    private MockMvc mvcWithAdvice;

    @BeforeEach
    void setUp() {
        reviewService = mock(ReviewService.class);
        placeQueryService = mock(PlaceQueryService.class);
        profileService = mock(SocialProfileService.class);
        ReviewController controller = new ReviewController(reviewService, placeQueryService, profileService);
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new FixedAccountResolver(new AccountRef(ACCOUNT_ID)))
                .build();
        mvcWithAdvice = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new FixedAccountResolver(new AccountRef(ACCOUNT_ID)))
                .build();
    }

    @Test
    void createReview_returns201_withAllFields_andNullAuthorName() throws Exception {
        when(reviewService.createReview(ACCOUNT_ID, PLACE_ID, BigDecimal.valueOf(5), "Cảnh đẹp"))
                .thenReturn(review(ACCOUNT_ID, 5, "Cảnh đẹp"));

        mvc.perform(post("/api/app/v1/places/{placeId}/reviews", PLACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"content\":\"Cảnh đẹp\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(REVIEW_ID.toString()))
                .andExpect(jsonPath("$.data.placeId").value(PLACE_ID.toString()))
                .andExpect(jsonPath("$.data.rating").value(5))
                .andExpect(jsonPath("$.data.content").value("Cảnh đẹp"))
                .andExpect(jsonPath("$.data", hasKey("authorName")))
                .andExpect(jsonPath("$.data.authorName").value(nullValue()));

        verify(placeQueryService).require(PLACE_ID);
    }

    @Test
    void createReview_ratingOutOfRange_isRejected_andNothingIsSaved() throws Exception {
        mvc.perform(post("/api/app/v1/places/{placeId}/reviews", PLACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":6,\"content\":\"x\"}"))
                .andExpect(status().isBadRequest());

        verify(reviewService, never()).createReview(any(), any(), any(), any());
    }

    @Test
    void getReviews_returnsPage_withNullAuthorName() throws Exception {
        UUID otherAuthor = UUID.fromString("0192f000-0000-7000-8000-0000000000b2");
        when(reviewService.getPlaceReviews(PLACE_ID, PageRequest.of(0, 10)))
                .thenReturn(new PageImpl<>(List.of(review(otherAuthor, 4, "Ổn")), PageRequest.of(0, 10), 1));

        mvc.perform(get("/api/app/v1/places/{placeId}/reviews", PLACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].id").value(REVIEW_ID.toString()))
                .andExpect(jsonPath("$.data[0].rating").value(4))
                .andExpect(jsonPath("$.data[0].content").value("Ổn"))
                .andExpect(jsonPath("$.data[0]", hasKey("authorName")))
                .andExpect(jsonPath("$.data[0].authorName").value(nullValue()))
                .andExpect(jsonPath("$.pagination.total").value(1));

        verify(placeQueryService).require(PLACE_ID);
    }

    @Test
    void createReview_validationErrorsAndMissingPlace_returnProperErrorCodes() throws Exception {
        mvcWithAdvice.perform(post("/api/app/v1/places/{placeId}/reviews", PLACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":0,\"content\":\"x\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));

        mvcWithAdvice.perform(post("/api/app/v1/places/{placeId}/reviews", PLACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"x\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));

        mvcWithAdvice.perform(post("/api/app/v1/places/{placeId}/reviews", PLACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":4,\"content\":\" \"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));

        when(placeQueryService.require(PLACE_ID)).thenThrow(new ApiException(ErrorCode.PLACE_NOT_FOUND));
        mvcWithAdvice.perform(post("/api/app/v1/places/{placeId}/reviews", PLACE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":4,\"content\":\"Hay\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("PLACE_NOT_FOUND"));
    }

    @Test
    void updateAndDeleteReview_work_andMapReviewNotFoundAndUnauthorized() throws Exception {
        when(reviewService.updateReview(PLACE_ID, REVIEW_ID, ACCOUNT_ID, BigDecimal.valueOf(3), "Tạm ổn"))
                .thenReturn(review(ACCOUNT_ID, 3, "Tạm ổn"));
        when(profileService.displayNameOf(ACCOUNT_ID)).thenReturn("An");

        mvcWithAdvice.perform(put("/api/app/v1/places/{placeId}/reviews/{reviewId}", PLACE_ID, REVIEW_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":3,\"content\":\"Tạm ổn\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rating").value(3))
                .andExpect(jsonPath("$.data.content").value("Tạm ổn"))
                .andExpect(jsonPath("$.data.authorName").value("An"));

        mvcWithAdvice.perform(delete("/api/app/v1/places/{placeId}/reviews/{reviewId}", PLACE_ID, REVIEW_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        verify(reviewService).deleteReview(PLACE_ID, REVIEW_ID, ACCOUNT_ID);

        doThrow(new ApiException(ErrorCode.REVIEW_NOT_FOUND))
                .when(reviewService).deleteReview(PLACE_ID, REVIEW_ID, ACCOUNT_ID);
        mvcWithAdvice.perform(delete("/api/app/v1/places/{placeId}/reviews/{reviewId}", PLACE_ID, REVIEW_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("REVIEW_NOT_FOUND"))
                .andExpect(jsonPath("$.error.messageVi").value("Không tìm thấy đánh giá."));

        doThrow(new ApiException(ErrorCode.UNAUTHORIZED))
                .when(reviewService).updateReview(any(), any(), any(), any(), any());
        mvcWithAdvice.perform(put("/api/app/v1/places/{placeId}/reviews/{reviewId}", PLACE_ID, REVIEW_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":3,\"content\":\"x\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    private static ReviewEntity review(UUID authorId, int rating, String content) {
        return ReviewEntity.builder()
                .id(REVIEW_ID)
                .accountId(authorId)
                .placeId(PLACE_ID)
                .rating(BigDecimal.valueOf(rating))
                .content(content)
                .createdAt(CREATED_AT)
                .updatedAt(CREATED_AT)
                .build();
    }
}
