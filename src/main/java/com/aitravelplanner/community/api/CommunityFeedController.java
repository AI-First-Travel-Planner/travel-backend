package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.community.api.dto.FeedItemResponse;
import com.aitravelplanner.community.application.CommunityFeedService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * {@code community-api.md} v0.1.2 §2.7: bảng tin Khám phá. {@code tab}, {@code destinationId} nhận dạng chuỗi để
 * thiếu hoặc sai đều trả {@code 422 COMMON_VALIDATION_FAILED} (§2), không phải {@code 400}.
 */
@RestController
public class CommunityFeedController {

    private final CommunityFeedService service;

    public CommunityFeedController(CommunityFeedService service) {
        this.service = service;
    }

    @GetMapping(ApiPaths.COMMUNITY_FEED)
    public ApiResponse<List<FeedItemResponse>> feed(
            @CurrentAccount AccountRef account,
            @RequestParam(required = false) String tab,
            @RequestParam(required = false) String destinationId,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        CommunityFeedService.Result page = service.list(account, tab, destinationId, limit, offset);
        return ApiResponse.page(page.items().stream().map(FeedItemResponse::of).toList(),
                new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }
}
