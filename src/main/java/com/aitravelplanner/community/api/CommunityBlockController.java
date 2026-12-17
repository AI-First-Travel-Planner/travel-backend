package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.community.api.dto.BlockResponse;
import com.aitravelplanner.community.api.dto.ProfileSummaryResponse;
import com.aitravelplanner.community.application.CommunityBlockService;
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

/** {@code community-api.md} v0.1.2 §2.3: chặn, bỏ chặn, danh sách đã chặn. */
@RestController
public class CommunityBlockController {

    private final CommunityBlockService service;

    public CommunityBlockController(CommunityBlockService service) {
        this.service = service;
    }

    @PutMapping(ApiPaths.COMMUNITY_BLOCK)
    public ApiResponse<BlockResponse> block(@CurrentAccount AccountRef account, @PathVariable UUID accountId) {
        service.block(account, accountId);
        return ApiResponse.ok(new BlockResponse(true));
    }

    @DeleteMapping(ApiPaths.COMMUNITY_BLOCK)
    public ApiResponse<BlockResponse> unblock(@CurrentAccount AccountRef account, @PathVariable UUID accountId) {
        service.unblock(account, accountId);
        return ApiResponse.ok(new BlockResponse(false));
    }

    /** {@code limit}/{@code offset} ngoài khoảng ⇒ {@code 422 COMMON_VALIDATION_FAILED}. */
    @GetMapping(ApiPaths.COMMUNITY_ME_BLOCKS)
    public ApiResponse<List<ProfileSummaryResponse>> list(
            @CurrentAccount AccountRef account,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        CommunityBlockService.Page page = service.list(account, limit, offset);
        return ApiResponse.page(page.items().stream().map(ProfileSummaryResponse::from).toList(),
                new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }
}
