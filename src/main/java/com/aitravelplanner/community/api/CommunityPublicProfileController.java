package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.community.api.dto.ProfileResponse;
import com.aitravelplanner.community.application.CommunityProfileService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** {@code community-api.md} v0.1.2 §2.1: xem hồ sơ người khác theo id, theo tên người dùng. */
@RestController
public class CommunityPublicProfileController {

    private final CommunityProfileService service;

    public CommunityPublicProfileController(CommunityProfileService service) {
        this.service = service;
    }

    @GetMapping(ApiPaths.COMMUNITY_PROFILE)
    public ApiResponse<ProfileResponse> byId(@CurrentAccount AccountRef account, @PathVariable UUID accountId) {
        return ApiResponse.ok(ProfileResponse.of(service.view(account, accountId)));
    }

    @GetMapping(ApiPaths.COMMUNITY_PROFILE_BY_USERNAME)
    public ApiResponse<ProfileResponse> byUsername(@CurrentAccount AccountRef account,
                                                   @PathVariable String username) {
        return ApiResponse.ok(ProfileResponse.of(service.viewByUsername(account, username)));
    }
}
