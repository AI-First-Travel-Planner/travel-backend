package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.community.api.dto.ReviewRequest;
import com.aitravelplanner.community.api.dto.ReviewResponse;
import com.aitravelplanner.community.application.PlaceReviewService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** {@code community-api.md} v0.1.2 §2.11: viết, sửa, xoá đánh giá địa điểm của mình. */
@RestController
public class PlaceReviewController {

    private final PlaceReviewService service;

    public PlaceReviewController(PlaceReviewService service) {
        this.service = service;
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

    @DeleteMapping(ApiPaths.COMMUNITY_PLACE_MY_REVIEW)
    public ApiResponse<ReviewResponse.Deleted> delete(@CurrentAccount AccountRef account,
                                                      @PathVariable String placeId) {
        return ApiResponse.ok(new ReviewResponse.Deleted(service.delete(account, placeId)));
    }
}
