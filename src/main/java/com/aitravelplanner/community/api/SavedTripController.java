package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.community.api.dto.SavedItemResponse;
import com.aitravelplanner.community.application.SavedTripService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

/** {@code community-api.md} v0.1.2 §2.10: lưu, bỏ lưu chuyến được chia sẻ. */
@RestController
public class SavedTripController {

    private final SavedTripService service;

    public SavedTripController(SavedTripService service) {
        this.service = service;
    }

    @PutMapping(ApiPaths.COMMUNITY_SAVED_SHARED_TRIP)
    public ApiResponse<SavedItemResponse> save(@CurrentAccount AccountRef account,
                                               @PathVariable String sharedTripId) {
        return ApiResponse.ok(SavedItemResponse.of(service.save(account, sharedTripId)));
    }

    @DeleteMapping(ApiPaths.COMMUNITY_SAVED_SHARED_TRIP)
    public ApiResponse<SavedItemResponse.Unsaved> unsave(@CurrentAccount AccountRef account,
                                                         @PathVariable String sharedTripId) {
        service.unsave(account, sharedTripId);
        return ApiResponse.ok(SavedItemResponse.Unsaved.INSTANCE);
    }
}
