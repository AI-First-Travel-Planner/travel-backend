package com.aitravelplanner.account.api;

import com.aitravelplanner.account.api.dto.PhonePasswordResetRequest;
import com.aitravelplanner.account.api.dto.PhoneRegistrationRequest;
import com.aitravelplanner.account.api.dto.PhoneSignInRequest;
import com.aitravelplanner.account.api.dto.SignedInAccountResponse;
import com.aitravelplanner.account.application.PhoneAccountService;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.security.AuthenticatedIdentity;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** {@code account-api.md} v1.0 §2.11–2.13 (TASK-044). Controller chỉ map request ↔ DTO (rule 03 luật 5). */
@RestController
public class PhoneAccountController {

    private final PhoneAccountService phoneAccounts;

    public PhoneAccountController(PhoneAccountService phoneAccounts) {
        this.phoneAccounts = phoneAccounts;
    }

    /** §2.11 — token OTP, chưa cần tài khoản ATP. */
    @PostMapping(ApiPaths.ACCOUNT_PHONE_REGISTRATIONS)
    @Idempotent
    @AllowUnregistered
    public ResponseEntity<ApiResponse<SignedInAccountResponse>> register(
            @AuthenticationPrincipal AuthenticatedIdentity identity, @RequestBody PhoneRegistrationRequest request) {
        PhoneAccountService.SignedIn result = phoneAccounts.register(identity, request.password(), request.accepted(),
                request.termsVersion(), request.displayNameInput());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(SignedInAccountResponse.from(result)));
    }

    /** §2.12 — công khai, không {@code Idempotency-Key}. */
    @PostMapping(ApiPaths.ACCOUNT_SESSIONS)
    public ApiResponse<SignedInAccountResponse> signIn(@RequestBody PhoneSignInRequest request) {
        return ApiResponse.ok(SignedInAccountResponse.from(
                phoneAccounts.signIn(request.phoneNumber(), request.password())));
    }

    /** §2.13 — token OTP; tài khoản chưa có ⇒ service trả {@code 403}. */
    @PostMapping(ApiPaths.ACCOUNT_PHONE_PASSWORD_RESETS)
    @Idempotent
    @AllowUnregistered
    public ApiResponse<SignedInAccountResponse> resetPassword(@AuthenticationPrincipal AuthenticatedIdentity identity,
                                                              @RequestBody PhonePasswordResetRequest request) {
        return ApiResponse.ok(SignedInAccountResponse.from(
                phoneAccounts.resetPassword(identity, request.newPassword())));
    }
}
