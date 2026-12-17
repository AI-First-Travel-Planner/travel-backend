package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.community.api.dto.FollowResponse;
import com.aitravelplanner.community.application.CommunityFollowService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** {@code community-api.md} v0.1.2 §2.2: theo dõi, bỏ theo dõi. Tự idempotent. */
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
}
