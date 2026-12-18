package com.aitravelplanner.common.security;

import com.aitravelplanner.integrations.identity.SignInMethod;
import com.aitravelplanner.integrations.identity.VerifiedIdentity;

/**
 * Principal trong SecurityContext sau khi guard kiểm token xong.
 * Controller lấy bằng {@code @AuthenticationPrincipal AuthenticatedIdentity identity}.
 * Mã tài khoản ATP ({@code account.id}) do module {@code account} tra từ {@code subject} (TASK-003).
 * {@code phoneNumber}, {@code otp}: token số điện thoại ({@code account-api.md} v1.0, TASK-044).
 * {@code authTime}: claim {@code auth_time}, {@code null} khi không biết (TASK-066).
 */
public record AuthenticatedIdentity(String subject, String email, boolean emailVerified, SignInMethod signInMethod,
                                    String phoneNumber, boolean otp, java.time.Instant authTime) {

    public AuthenticatedIdentity(String subject, String email, boolean emailVerified, SignInMethod signInMethod,
                                 String phoneNumber, boolean otp) {
        this(subject, email, emailVerified, signInMethod, phoneNumber, otp, null);
    }

    public AuthenticatedIdentity(String subject, String email, boolean emailVerified, SignInMethod signInMethod) {
        this(subject, email, emailVerified, signInMethod, null, false, null);
    }

    public static AuthenticatedIdentity from(VerifiedIdentity identity) {
        return new AuthenticatedIdentity(identity.subject(), identity.email(), identity.emailVerified(),
                identity.signInMethod(), identity.phoneNumber(), identity.otp(), identity.authTime());
    }

    /** Không in subject/email/số điện thoại ra log (rule 04, NFR-ATP-03). */
    @Override
    public String toString() {
        return "AuthenticatedIdentity[signInMethod=" + signInMethod + ", emailVerified=" + emailVerified + ", otp="
                + otp + "]";
    }
}
