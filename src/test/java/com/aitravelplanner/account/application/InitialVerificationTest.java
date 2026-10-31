package com.aitravelplanner.account.application;

import com.aitravelplanner.account.domain.EmailVerification;
import com.aitravelplanner.common.security.AuthenticatedIdentity;
import com.aitravelplanner.integrations.identity.SignInMethod;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-003 · FR-T003-3 · AC-BE-03.5 phần trạng thái. */
class InitialVerificationTest {

    @Test
    void google_isNotRequired() {
        assertThat(AccountService.initialVerification(identity(SignInMethod.GOOGLE, true)))
                .isEqualTo(EmailVerification.NOT_REQUIRED);
    }

    @Test
    void emailPasswordUnverified_isUnverified() {
        assertThat(AccountService.initialVerification(identity(SignInMethod.EMAIL_PASSWORD, false)))
                .isEqualTo(EmailVerification.UNVERIFIED);
    }

    @Test
    void emailPasswordAlreadyVerified_isVerified() {
        assertThat(AccountService.initialVerification(identity(SignInMethod.EMAIL_PASSWORD, true)))
                .isEqualTo(EmailVerification.VERIFIED);
    }

    private static AuthenticatedIdentity identity(SignInMethod method, boolean verified) {
        return new AuthenticatedIdentity("sub", "x@example.com", verified, method);
    }
}
