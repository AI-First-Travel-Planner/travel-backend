package com.aitravelplanner.social.api.controller;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.itinerary.application.PlaceService;
import com.aitravelplanner.social.api.dto.ReviewRequest;
import com.aitravelplanner.social.api.dto.ReviewResponse;
import com.aitravelplanner.social.application.ReviewService;
import com.aitravelplanner.social.persistence.ReviewEntity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(ApiPaths.PLACES + "/{placeId}/reviews")
@Validated
@Tag(name = "reviews-controller", description = "Đánh giá địa điểm")
public class ReviewController {

    private final ReviewService reviewService;
    private final PlaceService placeService;

    public ReviewController(ReviewService reviewService, PlaceService placeService) {
        this.reviewService = reviewService;
        this.placeService = placeService;
    }

    @PostMapping
    @Operation(summary = "Viết đánh giá, mỗi người một đánh giá / địa điểm (ngoài contract v3.0)")
    public ResponseEntity<ApiResponse<ReviewResponse>> createReview(
            @CurrentAccount AccountRef account, @PathVariable UUID placeId, @Valid @RequestBody ReviewRequest request) {
        placeService.getPlace(placeId);
        ReviewEntity review = reviewService.createReview(account.id(), placeId, BigDecimal.valueOf(request.rating()),
                request.content());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(toResponse(review)));
    }

    @GetMapping
    @Operation(summary = "Đánh giá của địa điểm, mới nhất trước (ngoài contract v3.0)")
    public ApiResponse<List<ReviewResponse>> getReviews(
            @PathVariable UUID placeId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        placeService.getPlace(placeId);
        Page<ReviewEntity> reviews = reviewService.getPlaceReviews(placeId, PageRequest.of(page, size));
        return ApiResponse.page(reviews.getContent().stream().map(this::toResponse).toList(),
                new ApiResponse.Pagination(size, page * size, reviews.getTotalElements()));
    }

    private ReviewResponse toResponse(ReviewEntity r) {
        // TODO(display-name): authorName luôn null — chưa có nguồn tên hiển thị công khai sau khi bỏ user_profile
        // (TravelProfile TASK-004 không có tên; contract chưa có trường này). Không thay bằng email, Firebase UID
        // hay mã tài khoản. Journal 2026-11-15-remove-user-profile.
        return new ReviewResponse(r.getId(), r.getPlaceId(), r.getRating(), r.getContent(),
                null, r.getCreatedAt());
    }
}
