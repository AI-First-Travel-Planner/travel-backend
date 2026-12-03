package com.aitravelplanner.social.api.controller;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.itinerary.application.PlaceService;
import com.aitravelplanner.social.application.ReviewService;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Đánh giá địa điểm sau khi bỏ {@code user_profile} (journal 2026-11-15-remove-user-profile):
 * viết/đọc đánh giá vẫn chạy, response giữ nguyên các trường, {@code authorName} có mặt và bằng {@code null}.
 */
class ReviewControllerTest {

    private static final UUID ACCOUNT_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000a1");
    private static final UUID PLACE_ID = UUID.fromString("0192f000-0000-7000-8000-00000000a001");
    private static final UUID REVIEW_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000d4");
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 11, 15, 10, 0);

    private ReviewService reviewService;
    private PlaceService placeService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        reviewService = mock(ReviewService.class);
        placeService = mock(PlaceService.class);
        mvc = MockMvcBuilders.standaloneSetup(new ReviewController(reviewService, placeService))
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

        // Địa điểm phải tồn tại trước khi ghi đánh giá — hành vi giữ nguyên
        verify(placeService).getPlace(PLACE_ID);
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

        verify(placeService).getPlace(PLACE_ID);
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
