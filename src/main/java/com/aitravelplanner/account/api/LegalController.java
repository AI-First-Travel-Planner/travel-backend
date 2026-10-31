package com.aitravelplanner.account.api;

import com.aitravelplanner.account.api.dto.LegalResponse;
import com.aitravelplanner.account.application.LegalProperties;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** {@code GET /api/app/v1/account/legal} — không cần token (FR-BE-02). */
@RestController
public class LegalController {

    private final LegalProperties legal;

    public LegalController(LegalProperties legal) {
        this.legal = legal;
    }

    @GetMapping(ApiPaths.ACCOUNT_LEGAL)
    public ApiResponse<LegalResponse> legal() {
        return ApiResponse.ok(new LegalResponse(legal.termsVersion(), legal.termsUrl(), legal.privacyPolicyUrl()));
    }
}
