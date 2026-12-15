package com.aitravelplanner.social.api.controller;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.social.api.dto.FollowEntryResponse;
import com.aitravelplanner.social.api.dto.SocialProfileRequest;
import com.aitravelplanner.social.api.dto.SocialProfileResponse;
import com.aitravelplanner.social.application.SocialFollowService;
import com.aitravelplanner.social.application.SocialProfileService;
import com.aitravelplanner.social.persistence.SocialProfileEntity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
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
@RequestMapping(ApiPaths.COMMUNITY)
@Validated
@Tag(name = "social-profile-controller", description = "Hồ sơ công khai & theo dõi trong mạng xã hội")
public class SocialProfileController {

    private final SocialProfileService profileService;
    private final SocialFollowService followService;

    public SocialProfileController(SocialProfileService profileService, SocialFollowService followService) {
        this.profileService = profileService;
        this.followService = followService;
    }

    @GetMapping("/profile/me")
    @Operation(summary = "Xem hồ sơ công khai của bản thân")
    public ApiResponse<SocialProfileResponse> getMyProfile(@CurrentAccount AccountRef account) {
        SocialProfileEntity profile = profileService.requireByAccountId(account.id());
        return ApiResponse.ok(toResponse(profile, account.id()));
    }

    @PutMapping("/profile/me")
    @Operation(summary = "Tạo hoặc cập nhật hồ sơ công khai (displayName, avatarUrl, bio)")
    public ApiResponse<SocialProfileResponse> upsertMyProfile(
            @CurrentAccount AccountRef account,
            @Valid @RequestBody SocialProfileRequest request) {
        SocialProfileEntity profile = profileService.upsert(
                account.id(), request.displayName(), request.avatarUrl(), request.bio());
        return ApiResponse.ok(toResponse(profile, account.id()));
    }

    @GetMapping("/profiles/{accountId}")
    @Operation(summary = "Xem hồ sơ công khai của người dùng khác kèm thống kê theo dõi")
    public ApiResponse<SocialProfileResponse> getProfile(
            @CurrentAccount AccountRef viewer,
            @PathVariable UUID accountId) {
        SocialProfileEntity profile = profileService.requireByAccountId(accountId);
        return ApiResponse.ok(toResponse(profile, viewer.id()));
    }

    @PostMapping("/profiles/{accountId}/follow")
    @Operation(summary = "Theo dõi người dùng")
    public ApiResponse<SocialFollowService.FollowStats> follow(
            @CurrentAccount AccountRef viewer,
            @PathVariable UUID accountId) {
        return ApiResponse.ok(followService.follow(viewer.id(), accountId));
    }

    @DeleteMapping("/profiles/{accountId}/follow")
    @Operation(summary = "Bỏ theo dõi người dùng")
    public ApiResponse<SocialFollowService.FollowStats> unfollow(
            @CurrentAccount AccountRef viewer,
            @PathVariable UUID accountId) {
        return ApiResponse.ok(followService.unfollow(viewer.id(), accountId));
    }

    @GetMapping("/profiles/{accountId}/followers")
    @Operation(summary = "Danh sách người đang theo dõi tài khoản này, mới theo dõi trước")
    public ApiResponse<List<FollowEntryResponse>> followers(
            @CurrentAccount AccountRef viewer,
            @PathVariable UUID accountId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return entries(followService.followersOf(accountId, page, size), page, size);
    }

    @GetMapping("/profiles/{accountId}/following")
    @Operation(summary = "Danh sách người mà tài khoản này đang theo dõi, mới theo dõi trước")
    public ApiResponse<List<FollowEntryResponse>> following(
            @CurrentAccount AccountRef viewer,
            @PathVariable UUID accountId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return entries(followService.followingOf(accountId, page, size), page, size);
    }

    private ApiResponse<List<FollowEntryResponse>> entries(Page<SocialFollowService.FollowEntry> rows, int page,
                                                           int size) {
        List<FollowEntryResponse> items = rows.getContent().stream()
                .map(e -> new FollowEntryResponse(e.accountId(), e.displayName(), e.avatarUrl(), e.followedAt()))
                .toList();
        return ApiResponse.page(items, new ApiResponse.Pagination(size, page * size, rows.getTotalElements()));
    }

    private SocialProfileResponse toResponse(SocialProfileEntity profile, UUID viewerId) {
        SocialFollowService.FollowStats stats = followService.statsOf(profile.getAccountId(), viewerId);
        return new SocialProfileResponse(
                profile.getAccountId(),
                profile.getDisplayName(),
                profile.getAvatarUrl(),
                profile.getBio(),
                stats.followerCount(),
                stats.followingCount(),
                stats.following(),
                profile.getUpdatedAt());
    }
}
