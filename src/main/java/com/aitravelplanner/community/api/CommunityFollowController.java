package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.community.api.dto.FollowResponse;
import com.aitravelplanner.community.api.dto.ProfileSummaryResponse;
import com.aitravelplanner.community.application.CommunityFollowService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** {@code community-api.md} v0.1.2 §2.2: theo dõi, bỏ theo dõi (tự idempotent), danh sách theo dõi. */
@RestController
public class CommunityFollowController {

    private final CommunityFollowService service;

    public CommunityFollowController(CommunityFollowService service) {
        this.service = service;
    }

    @PutMapping(ApiPaths.COMMUNITY_PROFILE_FOLLOW)
    public ApiResponse<FollowResponse> follow(@CurrentAccount AccountRef account, @PathVariable UUID accountId) {
        return ApiResponse.ok(FollowResponse.from(service.follow(account, accountId)));
    }

    @DeleteMapping(ApiPaths.COMMUNITY_PROFILE_FOLLOW)
    public ApiResponse<FollowResponse> unfollow(@CurrentAccount AccountRef account, @PathVariable UUID accountId) {
        return ApiResponse.ok(FollowResponse.from(service.unfollow(account, accountId)));
    }

    /** {@code limit}/{@code offset} ngoài khoảng ⇒ {@code 422 COMMON_VALIDATION_FAILED}. */
    @GetMapping(ApiPaths.COMMUNITY_PROFILE_FOLLOWERS)
    public ApiResponse<List<ProfileSummaryResponse>> followers(
            @CurrentAccount AccountRef account, @PathVariable UUID accountId,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return page(service.list(account, accountId, true, limit, offset));
    }

    @GetMapping(ApiPaths.COMMUNITY_PROFILE_FOLLOWING)
    public ApiResponse<List<ProfileSummaryResponse>> following(
            @CurrentAccount AccountRef account, @PathVariable UUID accountId,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return page(service.list(account, accountId, false, limit, offset));
    }

    private static ApiResponse<List<ProfileSummaryResponse>> page(CommunityFollowService.Page p) {
        return ApiResponse.page(p.items().stream().map(ProfileSummaryResponse::from).toList(),
                new ApiResponse.Pagination(p.limit(), p.offset(), p.total()));
    }
}
