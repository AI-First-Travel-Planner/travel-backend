package com.aitravelplanner.common.security;

import com.aitravelplanner.integrations.identity.SignInMethod;
import com.aitravelplanner.integrations.identity.VerifiedIdentity;

/**
 * Principal trong SecurityContext sau khi guard kiểm token xong.
 * Controller lấy bằng {@code @AuthenticationPrincipal AuthenticatedIdentity identity}.
 * Mã tài khoản ATP ({@code account.id}) do module {@code account} tra từ {@code subject} (TASK-003).
 */
public record AuthenticatedIdentity(String subject, String email, boolean emailVerified, SignInMethod signInMethod) {

    public static AuthenticatedIdentity from(VerifiedIdentity identity) {
        return new AuthenticatedIdentity(identity.subject(), identity.email(), identity.emailVerified(),
                identity.signInMethod());
    }

    /** Không in subject/email ra log (rule 04, NFR-ATP-03). */
    @Override
    public String toString() {
        return "AuthenticatedIdentity[signInMethod=" + signInMethod + ", emailVerified=" + emailVerified + "]";
    }
}
