package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.community.api.dto.SavedItemResponse;
import com.aitravelplanner.community.application.SavedListService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** {@code community-api.md} v0.1.2 §2.10: danh sách đã lưu. */
@RestController
public class SavedListController {

    private final SavedListService service;

    public SavedListController(SavedListService service) {
        this.service = service;
    }

    @GetMapping(ApiPaths.COMMUNITY_ME_SAVED)
    public ApiResponse<List<SavedItemResponse>> list(@CurrentAccount AccountRef account,
                                                     @RequestParam(required = false) String kind,
                                                     @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
                                                     @RequestParam(defaultValue = "0") @Min(0) int offset) {
        SavedListService.Result page = service.list(account, kind, limit, offset);
        return ApiResponse.page(page.items().stream().map(SavedItemResponse::of).toList(),
                new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }
}
