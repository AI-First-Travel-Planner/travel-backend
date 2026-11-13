package com.aitravelplanner.account.api;

import com.aitravelplanner.account.api.dto.TravelProfileRequest;
import com.aitravelplanner.account.api.dto.TravelProfileResponse;
import com.aitravelplanner.account.application.TravelProfileService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** {@code account-api.md} v0.2 §2.7, §2.8. PUT tự idempotent — không cần {@code Idempotency-Key}. */
@RestController
public class TravelProfileController {

    private final TravelProfileService service;

    public TravelProfileController(TravelProfileService service) {
        this.service = service;
    }

    @GetMapping(ApiPaths.ACCOUNT_TRAVEL_PROFILE)
    public ApiResponse<TravelProfileResponse> get(@CurrentAccount AccountRef account) {
        return ApiResponse.ok(TravelProfileResponse.from(service.get(account)));
    }

    @PutMapping(ApiPaths.ACCOUNT_TRAVEL_PROFILE)
    public ApiResponse<TravelProfileResponse> put(@CurrentAccount AccountRef account,
                                                  @RequestBody TravelProfileRequest body) {
        return ApiResponse.ok(TravelProfileResponse.from(service.replace(account, body.age(), body.interests(),
                body.travelStyle(), body.usualBudgetVnd(), body.preferredTransport())));
    }
}
