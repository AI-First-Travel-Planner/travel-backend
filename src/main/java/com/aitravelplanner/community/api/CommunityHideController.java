package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.community.api.dto.HiddenResponse;
import com.aitravelplanner.community.application.CommunityHideService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** {@code community-api.md} v0.1.2 §2.3: ẩn, hiện lại mọi bài của một người. Tự idempotent. */
@RestController
public class CommunityHideController {

    private final CommunityHideService service;

    public CommunityHideController(CommunityHideService service) {
        this.service = service;
    }

    @PutMapping(ApiPaths.COMMUNITY_HIDDEN_AUTHOR)
    public ApiResponse<HiddenResponse> hide(@CurrentAccount AccountRef account, @PathVariable UUID accountId) {
        service.hide(account, accountId);
        return ApiResponse.ok(new HiddenResponse(true));
    }

    @DeleteMapping(ApiPaths.COMMUNITY_HIDDEN_AUTHOR)
    public ApiResponse<HiddenResponse> show(@CurrentAccount AccountRef account, @PathVariable UUID accountId) {
        service.show(account, accountId);
        return ApiResponse.ok(new HiddenResponse(false));
    }
}
