package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.community.api.dto.SharedTripResponse;
import com.aitravelplanner.community.api.dto.SharedTripSummaryResponse;
import com.aitravelplanner.community.application.SharedTripQueryService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** {@code community-api.md} v0.1.2 §2.6: xem chuyến được chia sẻ theo id, theo link, trang người đăng. */
@RestController
public class SharedTripController {

    private final SharedTripQueryService service;

    public SharedTripController(SharedTripQueryService service) {
        this.service = service;
    }

    @GetMapping(ApiPaths.COMMUNITY_SHARED_TRIP)
    public ApiResponse<SharedTripResponse> view(@CurrentAccount AccountRef account,
                                                @PathVariable String sharedTripId) {
        return ApiResponse.ok(SharedTripResponse.from(service.view(account, sharedTripId)));
    }

    @GetMapping(ApiPaths.COMMUNITY_SHARED_TRIP_BY_LINK)
    public ApiResponse<SharedTripResponse> viewByLink(@CurrentAccount AccountRef account,
                                                      @PathVariable String linkToken) {
        return ApiResponse.ok(SharedTripResponse.from(service.viewByLink(account, linkToken)));
    }

    @GetMapping(ApiPaths.COMMUNITY_PROFILE_SHARED_TRIPS)
    public ApiResponse<List<SharedTripSummaryResponse>> ofAuthor(
            @CurrentAccount AccountRef account,
            @PathVariable UUID accountId,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        SharedTripQueryService.Page page = service.listOfAuthor(account, accountId, limit, offset);
        return ApiResponse.page(page.items().stream().map(SharedTripSummaryResponse::from).toList(),
                new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }
}
