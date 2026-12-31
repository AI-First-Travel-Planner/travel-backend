package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.community.api.dto.ProfileRequest;
import com.aitravelplanner.community.api.dto.ProfileResponse;
import com.aitravelplanner.community.api.dto.ProfileSummaryResponse;
import com.aitravelplanner.community.api.dto.UsernameAvailabilityResponse;
import com.aitravelplanner.community.application.CommunityAvatarService;
import com.aitravelplanner.community.application.CommunityProfileService;
import com.aitravelplanner.community.application.ProfileSearchService;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** {@code community-api.md} v0.5 §2.1: hồ sơ, ảnh đại diện của mình, kiểm tên, tìm người. PUT, DELETE tự idempotent. */
@RestController
public class CommunityProfileController {

    private final CommunityProfileService service;
    private final CommunityAvatarService avatars;
    private final ProfileSearchService search;

    public CommunityProfileController(CommunityProfileService service, CommunityAvatarService avatars,
                                      ProfileSearchService search) {
        this.search = search;
        this.service = service;
        this.avatars = avatars;
    }

    @GetMapping(ApiPaths.COMMUNITY_ME_PROFILE)
    public ApiResponse<ProfileResponse> get(@CurrentAccount AccountRef account) {
        return ApiResponse.ok(ProfileResponse.mine(service.get(account)));
    }

    @PutMapping(ApiPaths.COMMUNITY_ME_PROFILE)
    public ApiResponse<ProfileResponse> put(@CurrentAccount AccountRef account, @RequestBody ProfileRequest body) {
        return ApiResponse.ok(ProfileResponse.mine(service.replace(account, body.displayName(), body.username(),
                body.bio(), body.profileVisibility())));
    }

    @PutMapping(ApiPaths.COMMUNITY_ME_AVATAR)
    public ApiResponse<ProfileResponse> setAvatar(@CurrentAccount AccountRef account,
                                                  @RequestBody(required = false) JsonNode body) {
        JsonNode mediaId = body == null ? null : body.get("mediaId");
        return ApiResponse.ok(ProfileResponse.mine(avatars.set(account,
                mediaId == null || !mediaId.isTextual() ? null : mediaId.textValue())));
    }

    @DeleteMapping(ApiPaths.COMMUNITY_ME_AVATAR)
    public ApiResponse<ProfileResponse> removeAvatar(@CurrentAccount AccountRef account) {
        return ApiResponse.ok(ProfileResponse.mine(avatars.remove(account)));
    }

    /** {@code q}, {@code limit}, {@code offset} ngoài khoảng ⇒ {@code 422 COMMON_VALIDATION_FAILED}. */
    @GetMapping(ApiPaths.COMMUNITY_PROFILE_SEARCH)
    public ApiResponse<List<ProfileSummaryResponse>> search(
            @CurrentAccount AccountRef account, @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        ProfileSearchService.Page p = search.search(account, q, limit, offset);
        return ApiResponse.page(p.items().stream().map(ProfileSummaryResponse::from).toList(),
                new ApiResponse.Pagination(p.limit(), p.offset(), p.total()));
    }

    @GetMapping(ApiPaths.COMMUNITY_USERNAME_AVAILABILITY)
    public ApiResponse<UsernameAvailabilityResponse> availability(@CurrentAccount AccountRef account,
                                                                  @PathVariable String username) {
        return ApiResponse.ok(UsernameAvailabilityResponse.from(service.availability(account, username)));
    }
}
