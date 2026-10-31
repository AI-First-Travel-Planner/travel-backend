package com.aitravelplanner.account.api;

import com.aitravelplanner.account.api.dto.AccountResponse;
import com.aitravelplanner.account.api.dto.CreateAccountRequest;
import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.security.AuthenticatedIdentity;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** {@code account-api.md} v0.2 §2.2, §2.3. Controller chỉ map request ↔ DTO (rule 03 luật 5). */
@RestController
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    /** 201 tạo mới · 200 tài khoản của {@code sub} đã có (AC-F01.6). */
    @PostMapping(ApiPaths.ACCOUNT_ME)
    @Idempotent
    @AllowUnregistered
    public ResponseEntity<ApiResponse<AccountResponse>> create(@AuthenticationPrincipal AuthenticatedIdentity identity,
                                                               @Valid @RequestBody CreateAccountRequest request) {
        AccountService.CreateResult result = accountService.create(identity, request.consent().accepted(),
                request.consent().termsVersion());
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(ApiResponse.ok(AccountResponse.from(result.account())));
    }

    @GetMapping(ApiPaths.ACCOUNT_ME)
    public ApiResponse<AccountResponse> me(@AuthenticationPrincipal AuthenticatedIdentity identity) {
        return ApiResponse.ok(AccountResponse.from(accountService.getAndSync(identity)));
    }
}
