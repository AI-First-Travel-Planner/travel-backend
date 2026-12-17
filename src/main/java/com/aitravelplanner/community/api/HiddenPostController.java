package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.community.api.dto.HiddenResponse;
import com.aitravelplanner.community.application.HiddenPostService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

/** {@code community-api.md} v0.1.2 §2.3: ẩn một bài, hoàn tác. Tự idempotent. */
@RestController
public class HiddenPostController {

    private final HiddenPostService service;

    public HiddenPostController(HiddenPostService service) {
        this.service = service;
    }

    @PutMapping(ApiPaths.COMMUNITY_HIDDEN_POST)
    public ApiResponse<HiddenResponse> hide(@CurrentAccount AccountRef account, @PathVariable String postId) {
        service.hide(account, postId);
        return ApiResponse.ok(new HiddenResponse(true));
    }

    @DeleteMapping(ApiPaths.COMMUNITY_HIDDEN_POST)
    public ApiResponse<HiddenResponse> unhide(@CurrentAccount AccountRef account, @PathVariable String postId) {
        service.unhide(account, postId);
        return ApiResponse.ok(new HiddenResponse(false));
    }
}
