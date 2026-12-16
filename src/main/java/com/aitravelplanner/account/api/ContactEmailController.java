package com.aitravelplanner.account.api;

import com.aitravelplanner.account.api.dto.AccountResponse;
import com.aitravelplanner.account.api.dto.ContactEmailRequest;
import com.aitravelplanner.account.api.dto.EmailVerificationSentResponse;
import com.aitravelplanner.account.application.ContactEmailService;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.security.AuthenticatedIdentity;
import com.aitravelplanner.common.security.BearerTokenAuthenticationFilter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** {@code account-api.md} v1.0 §2.14, §2.15 (TASK-045). */
@RestController
public class ContactEmailController {

    private final ContactEmailService contactEmails;

    public ContactEmailController(ContactEmailService contactEmails) {
        this.contactEmails = contactEmails;
    }

    @PutMapping(ApiPaths.ACCOUNT_CONTACT_EMAIL)
    public ApiResponse<AccountResponse> put(@AuthenticationPrincipal AuthenticatedIdentity identity,
                                            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
                                            @RequestBody ContactEmailRequest request) {
        return ApiResponse.ok(AccountResponse.from(contactEmails.put(identity.subject(), request.email(),
                BearerTokenAuthenticationFilter.bearerToken(authorization))));
    }

    @DeleteMapping(ApiPaths.ACCOUNT_CONTACT_EMAIL)
    public ApiResponse<AccountResponse> delete(@AuthenticationPrincipal AuthenticatedIdentity identity) {
        return ApiResponse.ok(AccountResponse.from(contactEmails.delete(identity.subject())));
    }

    @PostMapping(ApiPaths.ACCOUNT_CONTACT_EMAIL_VERIFICATION)
    @Idempotent
    public ResponseEntity<ApiResponse<EmailVerificationSentResponse>> resendVerification(
            @AuthenticationPrincipal AuthenticatedIdentity identity,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization) {
        java.time.Instant sentAt = contactEmails.resendVerification(identity.subject(),
                BearerTokenAuthenticationFilter.bearerToken(authorization));
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.ok(new EmailVerificationSentResponse(sentAt)));
    }
}
