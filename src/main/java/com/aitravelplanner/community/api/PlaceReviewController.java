package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.community.api.dto.ReviewRequest;
import com.aitravelplanner.community.api.dto.ReviewResponse;
import com.aitravelplanner.community.api.dto.ReviewSummaryResponse;
import com.aitravelplanner.community.api.dto.SharedTripSummaryResponse;
import com.aitravelplanner.community.application.PlaceReviewQueryService;
import com.aitravelplanner.community.application.PlaceReviewService;
import com.aitravelplanner.community.application.PlaceSharedTripService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** {@code community-api.md} v0.1.2 §2.11: đánh giá địa điểm (TASK-064 ghi, TASK-065 đọc), chuyến có ghé nơi. */
@RestController
public class PlaceReviewController {

    private final PlaceReviewService service;
    private final PlaceReviewQueryService queries;
    private final PlaceSharedTripService sharedTrips;

    public PlaceReviewController(PlaceReviewService service, PlaceReviewQueryService queries,
                                 PlaceSharedTripService sharedTrips) {
        this.service = service;
        this.queries = queries;
        this.sharedTrips = sharedTrips;
    }

    @PutMapping(ApiPaths.COMMUNITY_PLACE_MY_REVIEW)
    public ResponseEntity<ApiResponse<ReviewResponse>> write(@CurrentAccount AccountRef account,
                                                             @PathVariable String placeId,
                                                             @RequestBody(required = false) ReviewRequest request) {
        PlaceReviewService.Written w = service.write(account, placeId, request == null ? null : request.stars(),
                request == null ? null : request.content());
        return ResponseEntity.status(w.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(ApiResponse.ok(ReviewResponse.from(w.review())));
    }

    @GetMapping(ApiPaths.COMMUNITY_PLACE_REVIEWS)
    public ApiResponse<List<ReviewResponse>> list(@CurrentAccount AccountRef account, @PathVariable String placeId,
                                                  @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
                                                  @RequestParam(defaultValue = "0") @Min(0) int offset) {
        PlaceReviewQueryService.ReviewPage page = queries.list(account, placeId, limit, offset);
        return ApiResponse.page(page.items().stream().map(ReviewResponse::from).toList(),
                new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }

    @GetMapping(ApiPaths.COMMUNITY_PLACE_REVIEW_SUMMARY)
    public ApiResponse<ReviewSummaryResponse> summary(@CurrentAccount AccountRef account,
                                                      @PathVariable String placeId) {
        return ApiResponse.ok(ReviewSummaryResponse.from(queries.summary(account, placeId)));
    }

    @GetMapping(ApiPaths.COMMUNITY_PLACE_SHARED_TRIPS)
    public ApiResponse<List<SharedTripSummaryResponse>> sharedTrips(
            @CurrentAccount AccountRef account, @PathVariable String placeId,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        PlaceSharedTripService.Result page = sharedTrips.list(account, placeId, limit, offset);
        return ApiResponse.page(page.items().stream().map(SharedTripSummaryResponse::from).toList(),
                new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }

    @DeleteMapping(ApiPaths.COMMUNITY_PLACE_MY_REVIEW)
    public ApiResponse<ReviewResponse.Deleted> delete(@CurrentAccount AccountRef account,
                                                      @PathVariable String placeId) {
        return ApiResponse.ok(new ReviewResponse.Deleted(service.delete(account, placeId)));
    }
}
