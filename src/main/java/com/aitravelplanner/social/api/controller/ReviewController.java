package com.aitravelplanner.social.api.controller;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.place.application.PlaceQueryService;
import com.aitravelplanner.social.api.dto.ReviewRequest;
import com.aitravelplanner.social.api.dto.ReviewResponse;
import com.aitravelplanner.social.application.ReviewService;
import com.aitravelplanner.social.application.SocialProfileService;
import com.aitravelplanner.social.persistence.ReviewEntity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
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
    private final PlaceQueryService placeQueryService;
    private final SocialProfileService profileService;

    public ReviewController(ReviewService reviewService,
                            PlaceQueryService placeQueryService,
                            SocialProfileService profileService) {
        this.reviewService = reviewService;
        this.placeQueryService = placeQueryService;
        this.profileService = profileService;
    }

    @PostMapping
    @Operation(summary = "Viết đánh giá, mỗi người một đánh giá / địa điểm (ngoài contract v3.0)")
    public ResponseEntity<ApiResponse<ReviewResponse>> createReview(
            @CurrentAccount AccountRef account, @PathVariable UUID placeId, @Valid @RequestBody ReviewRequest request) {
        placeQueryService.require(placeId);
        ReviewEntity review = reviewService.createReview(account.id(), placeId, BigDecimal.valueOf(request.rating()),
                request.content());
        String authorName = profileService.displayNameOf(account.id());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(toResponse(review, authorName)));
    }

    @GetMapping
    @Operation(summary = "Đánh giá của địa điểm, mới nhất trước (ngoài contract v3.0)")
    public ApiResponse<List<ReviewResponse>> getReviews(
            @PathVariable UUID placeId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        placeQueryService.require(placeId);
        Page<ReviewEntity> reviews = reviewService.getPlaceReviews(placeId, PageRequest.of(page, size));
        Set<UUID> authorIds = reviews.getContent().stream()
                .map(ReviewEntity::getAccountId)
                .collect(Collectors.toSet());
        Map<UUID, String> names = profileService.displayNamesOf(authorIds);
        return ApiResponse.page(
                reviews.getContent().stream().map(r -> toResponse(r, names.get(r.getAccountId()))).toList(),
                new ApiResponse.Pagination(size, page * size, reviews.getTotalElements()));
    }

    @PutMapping("/{reviewId}")
    @Operation(summary = "Sửa đánh giá của chính mình (ngoài contract v3.0)")
    public ApiResponse<ReviewResponse> updateReview(
            @CurrentAccount AccountRef account, @PathVariable UUID placeId, @PathVariable UUID reviewId,
            @Valid @RequestBody ReviewRequest request) {
        placeQueryService.require(placeId);
        ReviewEntity review = reviewService.updateReview(placeId, reviewId, account.id(),
                BigDecimal.valueOf(request.rating()), request.content());
        return ApiResponse.ok(toResponse(review, profileService.displayNameOf(account.id())));
    }

    @DeleteMapping("/{reviewId}")
    @Operation(summary = "Xoá đánh giá của chính mình (ngoài contract v3.0)")
    public ApiResponse<Void> deleteReview(
            @CurrentAccount AccountRef account, @PathVariable UUID placeId, @PathVariable UUID reviewId) {
        placeQueryService.require(placeId);
        reviewService.deleteReview(placeId, reviewId, account.id());
        return ApiResponse.ok(null);
    }

    private ReviewResponse toResponse(ReviewEntity r, String authorName) {
        return new ReviewResponse(r.getId(), r.getPlaceId(), r.getRating(), r.getContent(),
                authorName, r.getCreatedAt());
    }
}
