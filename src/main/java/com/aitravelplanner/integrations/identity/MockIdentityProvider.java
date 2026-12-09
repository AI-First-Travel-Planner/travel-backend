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
    /** Danh tính email chưa xác minh, không seed tài khoản ({@code account-api.md} v0.3 §5, TASK-034). */
    public static final String TOKEN_EMAIL_NEW = PREFIX + "email-new";

    private static final Map<String, VerifiedIdentity> IDENTITIES = Map.of(
            TOKEN_USER_A, new VerifiedIdentity("mock-user-a", "user-a@example.com", true, SignInMethod.EMAIL_PASSWORD),
            TOKEN_USER_B, new VerifiedIdentity("mock-user-b", "user-b@example.com", true, SignInMethod.EMAIL_PASSWORD),
            TOKEN_USER_UNVERIFIED, new VerifiedIdentity("mock-user-unverified", "user-unverified@example.com", false,
                    SignInMethod.EMAIL_PASSWORD),
            TOKEN_GOOGLE_NEW, new VerifiedIdentity("mock-google-new", "google-new@example.com", true, SignInMethod.GOOGLE),
            TOKEN_MAIL_DOWN, new VerifiedIdentity("mock-mail-down", "mail-down@example.com", false,
                    SignInMethod.EMAIL_PASSWORD),
            TOKEN_EMAIL_NEW, new VerifiedIdentity("mock-email-new", "email-new@example.com", false,
                    SignInMethod.EMAIL_PASSWORD)
    );

    private final java.util.concurrent.atomic.AtomicInteger failNextDeletes = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.List<String> deletedSubjects = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final java.util.Set<String> verifiedAtIdp = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Theo danh tính mock, hoặc đã đánh dấu bằng {@link #markVerifiedAtIdp} (TASK-034). */
    @Override
    public boolean isEmailVerified(String subject) {
        if (verifiedAtIdp.contains(subject)) {
            return true;
        }
        return IDENTITIES.values().stream()
                .anyMatch(i -> i.subject().equals(subject) && i.emailVerified());
    }

    /** Giả lập người dùng vừa xác minh trên trình duyệt. */
    public void markVerifiedAtIdp(String subject) {
        verifiedAtIdp.add(subject);
    }

    /** Ghi lại {@code subject} đã xoá; {@link #failNextDeletes} cho test lỗi IdP (TASK-017). */
    @Override
    public void deleteUser(String subject) {
        if (failNextDeletes.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            throw new IdentityUnavailableException("mock IdP delete failure", null);
        }
        deletedSubjects.add(subject);
    }

    public void failNextDeletes(int times) {
        failNextDeletes.set(times);
    }

    public java.util.List<String> deletedSubjects() {
        return java.util.List.copyOf(deletedSubjects);
    }

    public void resetDeletions() {
        failNextDeletes.set(0);
        deletedSubjects.clear();
    }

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
