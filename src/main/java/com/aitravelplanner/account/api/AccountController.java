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
    private final com.aitravelplanner.account.application.SignOutService signOut;
    private final com.aitravelplanner.account.application.AccountDeletionService deletion;

    public AccountController(AccountService accountService,
                             com.aitravelplanner.account.application.SignOutService signOut,
                             com.aitravelplanner.account.application.AccountDeletionService deletion) {
        this.accountService = accountService;
        this.signOut = signOut;
        this.deletion = deletion;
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

    /** {@code account-api.md} §2.6 (TASK-017): thu hồi đúng token đang trình. Không cần {@code Idempotency-Key}. */
    @PostMapping(ApiPaths.ACCOUNT_SIGN_OUT)
    public ApiResponse<com.aitravelplanner.account.api.dto.SignOutResponse> signOut(
            @CurrentAccount com.aitravelplanner.account.domain.AccountRef account,
            @org.springframework.web.bind.annotation.RequestHeader(org.springframework.http.HttpHeaders.AUTHORIZATION)
            String authorization) {
        String token = com.aitravelplanner.common.security.BearerTokenAuthenticationFilter.bearerToken(authorization);
        return ApiResponse.ok(new com.aitravelplanner.account.api.dto.SignOutResponse(signOut.signOut(account, token)));
    }

    /**
     * {@code account-api.md} §2.9 (TASK-017). {@link AllowUnregistered}: gọi lại sau khi dữ liệu đã xoá (tài khoản không
     * còn) phải chạy tiếp bước xoá danh tính IdP; danh tính chưa từng đăng ký ⇒ service trả {@code 403}.
     */
    @org.springframework.web.bind.annotation.DeleteMapping(ApiPaths.ACCOUNT_ME)
    @AllowUnregistered
    public ApiResponse<com.aitravelplanner.account.api.dto.AccountDeletedResponse> delete(
            @AuthenticationPrincipal AuthenticatedIdentity identity) {
        return ApiResponse.ok(new com.aitravelplanner.account.api.dto.AccountDeletedResponse(deletion.delete(identity)));
    }
}
