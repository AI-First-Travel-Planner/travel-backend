package com.aitravelplanner.integrations.identity;

import com.aitravelplanner.integrations.identity.IdentityVerificationException.Reason;

import java.util.Map;

/**
 * Magic token theo {@code account-api.md} v0.2 §5 — chỉ bật khi {@code INTEGRATION_IDENTITY=mock}
 * (dev, CI). Prod khởi động thất bại nếu đang mock (R-BE-09, xem {@link IdentityConfig}).
 */
public class MockIdentityProvider implements IdentityProvider {

    public static final String PREFIX = "mock:";

    public static final String TOKEN_USER_A = PREFIX + "user-a";
    public static final String TOKEN_USER_B = PREFIX + "user-b";
    public static final String TOKEN_USER_UNVERIFIED = PREFIX + "user-unverified";
    public static final String TOKEN_GOOGLE_NEW = PREFIX + "google-new";
    public static final String TOKEN_EXPIRED = PREFIX + "expired";
    public static final String TOKEN_MAIL_DOWN = PREFIX + "mail-down";

    private static final Map<String, VerifiedIdentity> IDENTITIES = Map.of(
            TOKEN_USER_A, new VerifiedIdentity("mock-user-a", "user-a@example.com", true, SignInMethod.EMAIL_PASSWORD),
            TOKEN_USER_B, new VerifiedIdentity("mock-user-b", "user-b@example.com", true, SignInMethod.EMAIL_PASSWORD),
            TOKEN_USER_UNVERIFIED, new VerifiedIdentity("mock-user-unverified", "user-unverified@example.com", false,
                    SignInMethod.EMAIL_PASSWORD),
            TOKEN_GOOGLE_NEW, new VerifiedIdentity("mock-google-new", "google-new@example.com", true, SignInMethod.GOOGLE),
            TOKEN_MAIL_DOWN, new VerifiedIdentity("mock-mail-down", "mail-down@example.com", false,
                    SignInMethod.EMAIL_PASSWORD)
    );

    @Override
    public VerifiedIdentity verify(String idToken) {
        if (TOKEN_EXPIRED.equals(idToken)) {
            throw new IdentityVerificationException(Reason.EXPIRED);
        }
        VerifiedIdentity identity = idToken == null ? null : IDENTITIES.get(idToken);
        if (identity == null) {
            throw new IdentityVerificationException(Reason.INVALID);
        }
        return identity;
    }
}
