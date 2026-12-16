package com.aitravelplanner.integrations.identity;

import java.time.Instant;

/**
 * Danh tính rút ra từ một ID token đã kiểm.
 * {@code subject} là {@code sub} của IdP (Firebase uid). {@code email}, {@code phoneNumber} là PII — {@link #toString()}
 * không in ra. {@code otp}: token vừa xác minh số bằng OTP ({@code sign_in_provider = phone}), chỉ dùng ở đăng ký và
 * đặt lại mật khẩu ({@code account-api.md} v1.0 §1.1, TASK-044). {@code issuedAt}: claim {@code iat}, {@code null} khi
 * không biết.
 */
public record VerifiedIdentity(String subject, String email, boolean emailVerified, SignInMethod signInMethod,
                               String phoneNumber, boolean otp, Instant issuedAt) {

    public VerifiedIdentity(String subject, String email, boolean emailVerified, SignInMethod signInMethod) {
        this(subject, email, emailVerified, signInMethod, null, false, null);
    }

    @Override
    public String toString() {
        return "VerifiedIdentity[signInMethod=" + signInMethod + ", emailVerified=" + emailVerified + ", otp=" + otp
                + "]";
    }
}
