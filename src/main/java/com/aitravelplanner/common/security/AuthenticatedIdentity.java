package com.aitravelplanner.common.security;

import com.aitravelplanner.integrations.identity.SignInMethod;
import com.aitravelplanner.integrations.identity.VerifiedIdentity;

/**
 * Principal trong SecurityContext sau khi guard kiểm token xong.
 * Controller lấy bằng {@code @AuthenticationPrincipal AuthenticatedIdentity identity}.
 * Mã tài khoản ATP ({@code account.id}) do module {@code account} tra từ {@code subject} (TASK-003).
 * {@code phoneNumber}, {@code otp}: token số điện thoại ({@code account-api.md} v1.0, TASK-044).
 * {@code authTime}: claim {@code auth_time}, {@code null} khi không biết (TASK-066). {@code displayName}: claim
 * {@code name}, PII (TASK-067).
 */
public record AuthenticatedIdentity(String subject, String email, boolean emailVerified, SignInMethod signInMethod,
                                    String phoneNumber, boolean otp, java.time.Instant authTime,
                                    String displayName) {

    public AuthenticatedIdentity(String subject, String email, boolean emailVerified, SignInMethod signInMethod,
                                 String phoneNumber, boolean otp, java.time.Instant authTime) {
        this(subject, email, emailVerified, signInMethod, phoneNumber, otp, authTime, null);
    }

    public AuthenticatedIdentity(String subject, String email, boolean emailVerified, SignInMethod signInMethod,
                                 String phoneNumber, boolean otp) {
        this(subject, email, emailVerified, signInMethod, phoneNumber, otp, null, null);
    }

    public AuthenticatedIdentity(String subject, String email, boolean emailVerified, SignInMethod signInMethod) {
        this(subject, email, emailVerified, signInMethod, null, false, null, null);
    }

    public static AuthenticatedIdentity from(VerifiedIdentity identity) {
        return new AuthenticatedIdentity(identity.subject(), identity.email(), identity.emailVerified(),
                identity.signInMethod(), identity.phoneNumber(), identity.otp(), identity.authTime(),
                identity.displayName());
    }

    /** Không in subject/email/số điện thoại ra log (rule 04, NFR-ATP-03). */
    @Override
    public String toString() {
        return "AuthenticatedIdentity[signInMethod=" + signInMethod + ", emailVerified=" + emailVerified + ", otp="
                + otp + "]";
    }
}
