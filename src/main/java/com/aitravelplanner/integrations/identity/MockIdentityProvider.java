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
    /** Token Google của danh tính {@code mock:user-unverified} — gộp Google vào email chưa xác minh (v1.1 §5, TASK-066). */
    public static final String TOKEN_USER_UNVERIFIED_GOOGLE = PREFIX + "user-unverified-google";
    /** Danh tính Google không có claim {@code name}, chưa có tài khoản ATP (v1.2 §5, TASK-067). */
    public static final String TOKEN_GOOGLE_NO_NAME = PREFIX + "google-no-name";

    // --- Số điện thoại (account-api.md v1.0.1 §5, TASK-044 FR-T044-12) ---
    public static final String PHONE_NEW_SUB = "mock-phone-new";
    public static final String PHONE_USER_SUB = "mock-phone-user";
    public static final String PHONE_USER_NUMBER = "+84900000002";
    public static final String PHONE_USER_PASSWORD = "mock-password-1";
    public static final String CUSTOM_TOKEN = "mock-custom-token";
    /** Token OTP ({@code sign_in_provider = phone}). */
    public static final String TOKEN_PHONE_NEW = PREFIX + "phone-new";
    public static final String TOKEN_PHONE_USER = PREFIX + "phone-user";
    public static final String TOKEN_PHONE_FOREIGN = PREFIX + "phone-foreign";
    /** Token {@code custom} (sau §2.12); hậu tố {@code @<epoch giây>} đặt {@code iat}, không có ⇒ {@code iat} = lúc kiểm.
     *  Thêm {@code ~<epoch giây>} đặt {@code ct_iat} (TASK-185). */
    public static final String TOKEN_PHONE_USER_SESSION = PREFIX + "phone-user-session";
    public static final String TOKEN_PHONE_NEW_SESSION = PREFIX + "phone-new-session";
    /** Token {@code password} của danh tính tài khoản số (đăng nhập thẳng IdP bằng email nội bộ) — FR-T044-3. */
    public static final String TOKEN_PHONE_USER_PASSWORD = PREFIX + "phone-user-password";
    static final String PHONE_USER_INTERNAL_EMAIL = "84900000002@phone.invalid";

    private static final Map<String, VerifiedIdentity> PHONE_IDENTITIES = Map.of(
            TOKEN_PHONE_NEW, new VerifiedIdentity(PHONE_NEW_SUB, null, false, SignInMethod.PHONE_PASSWORD,
                    "+84900000001", true, null),
            TOKEN_PHONE_USER, new VerifiedIdentity(PHONE_USER_SUB, null, false, SignInMethod.PHONE_PASSWORD,
                    PHONE_USER_NUMBER, true, null),
            TOKEN_PHONE_FOREIGN, new VerifiedIdentity("mock-phone-foreign", null, false, SignInMethod.PHONE_PASSWORD,
                    "+14155550100", true, null),
            TOKEN_PHONE_USER_PASSWORD, new VerifiedIdentity(PHONE_USER_SUB, PHONE_USER_INTERNAL_EMAIL, false,
                    SignInMethod.EMAIL_PASSWORD, null, false, null)
    );

    private static final Map<String, VerifiedIdentity> PHONE_SESSIONS = Map.of(
            TOKEN_PHONE_USER_SESSION, new VerifiedIdentity(PHONE_USER_SUB, PHONE_USER_INTERNAL_EMAIL, false,
                    SignInMethod.PHONE_PASSWORD, PHONE_USER_NUMBER, false, null),
            TOKEN_PHONE_NEW_SESSION, new VerifiedIdentity(PHONE_NEW_SUB, "84900000001@phone.invalid", false,
                    SignInMethod.PHONE_PASSWORD, "+84900000001", false, null)
    );

    private final Map<String, String> passwords = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, String> emails = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicInteger attachCalls = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger failNextAttach = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.Set<String> revoked = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.atomic.AtomicInteger emailUpdates = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger failNextEmailUpdate = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger failNextCurrentEmail = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger failNextCustomToken = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicBoolean timeoutNextEmailUpdate = new java.util.concurrent.atomic.AtomicBoolean();
    private volatile String lastCustomTokenSubject;

    /** Email coi như đã có người dùng khác ({@code account-api.md} v1.0 §5). */
    public static final String TAKEN_EMAIL = "taken@example.com";

    public MockIdentityProvider() {
        resetPhone();
        resetPasswordLinks();
    }

    private static final Map<String, VerifiedIdentity> IDENTITIES = Map.of(
            TOKEN_USER_A, new VerifiedIdentity("mock-user-a", "user-a@example.com", true, SignInMethod.EMAIL_PASSWORD),
            TOKEN_USER_B, new VerifiedIdentity("mock-user-b", "user-b@example.com", true, SignInMethod.EMAIL_PASSWORD),
            TOKEN_USER_UNVERIFIED, new VerifiedIdentity("mock-user-unverified", "user-unverified@example.com", false,
                    SignInMethod.EMAIL_PASSWORD),
            TOKEN_GOOGLE_NEW, new VerifiedIdentity("mock-google-new", "google-new@example.com", true, SignInMethod.GOOGLE)
                    .withDisplayName("Google New"),
            TOKEN_GOOGLE_NO_NAME, new VerifiedIdentity("mock-google-no-name", "google-no-name@example.com", true,
                    SignInMethod.GOOGLE),
            TOKEN_MAIL_DOWN, new VerifiedIdentity("mock-mail-down", "mail-down@example.com", false,
                    SignInMethod.EMAIL_PASSWORD),
            TOKEN_EMAIL_NEW, new VerifiedIdentity("mock-email-new", "email-new@example.com", false,
                    SignInMethod.EMAIL_PASSWORD),
            TOKEN_USER_UNVERIFIED_GOOGLE, new VerifiedIdentity("mock-user-unverified", "user-unverified@example.com",
                    true, SignInMethod.GOOGLE)
    );

    // --- Mật khẩu của danh tính email/Google (TASK-066) ---
    private final java.util.Set<String> passwordLinked = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.List<String> unlinkedSubjects = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final java.util.concurrent.atomic.AtomicInteger failNextUnlink = new java.util.concurrent.atomic.AtomicInteger();

    /** Gỡ mật khẩu: danh tính email của §5 có mật khẩu từ đầu; {@link #linkPassword} gắn thêm cho test. */
    @Override
    public boolean unlinkPassword(String subject) {
        if (failNextUnlink.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            throw new IdentityUnavailableException("mock IdP unlink failure", null);
        }
        if (!passwordLinked.remove(subject)) {
            return false;
        }
        unlinkedSubjects.add(subject);
        return true;
    }

    public void linkPassword(String subject) {
        passwordLinked.add(subject);
    }

    public void failNextUnlink(int times) {
        failNextUnlink.set(times);
    }

    public java.util.List<String> unlinkedSubjects() {
        return java.util.List.copyOf(unlinkedSubjects);
    }

    /** Trả về seed: mọi danh tính email của §5 có mật khẩu, chưa gỡ lần nào. */
    public void resetPasswordLinks() {
        passwordLinked.clear();
        IDENTITIES.values().stream().filter(i -> i.signInMethod() == SignInMethod.EMAIL_PASSWORD)
                .forEach(i -> passwordLinked.add(i.subject()));
        unlinkedSubjects.clear();
        failNextUnlink.set(0);
    }

    private final java.util.concurrent.atomic.AtomicInteger failNextDeletes = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.List<String> deletedSubjects = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final java.util.Set<String> verifiedAtIdp = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Theo danh tính mock, hoặc đã đánh dấu bằng {@link #markVerifiedAtIdp} (TASK-034). */
    @Override
    public boolean isEmailVerified(String subject) {
        if (verifiedAtIdp.contains(subject)) {
            return true;
        }
        // Token Google gộp (TASK-066) không đổi trạng thái của danh tính email trước khi gộp
        return IDENTITIES.entrySet().stream()
                .filter(e -> !TOKEN_USER_UNVERIFIED_GOOGLE.equals(e.getKey()))
                .map(Map.Entry::getValue)
                .anyMatch(i -> i.subject().equals(subject) && i.emailVerified());
    }

    /** Giả lập người dùng vừa xác minh trên trình duyệt. */
    public void markVerifiedAtIdp(String subject) {
        verifiedAtIdp.add(subject);
    }

    private final java.util.concurrent.atomic.AtomicReference<Runnable> onNextDelete = new java.util.concurrent.atomic.AtomicReference<>();

    /** Ghi lại {@code subject} đã xoá; {@link #failNextDeletes} cho test lỗi IdP (TASK-017). */
    @Override
    public void deleteUser(String subject) {
        Runnable hook = onNextDelete.getAndSet(null);
        if (hook != null) {
            hook.run();
        }
        if (failNextDeletes.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            // Như Firebase: thông điệp của ngoại lệ gốc có thể chứa uid
            throw new IdentityUnavailableException("mock IdP delete failure",
                    new IllegalStateException("no response for user " + subject));
        }
        deletedSubjects.add(subject);
        emails.remove(subject);
        passwords.remove(subject);
        verifiedAtIdp.remove(subject);
    }

    public void failNextDeletes(int times) {
        failNextDeletes.set(times);
    }

    /** Chạy một lần ở đầu lời gọi {@link #deleteUser} kế tiếp, để test giữ lời gọi giữa chừng (TASK-184). */
    public void onNextDelete(Runnable hook) {
        onNextDelete.set(hook);
    }

    public java.util.List<String> deletedSubjects() {
        return java.util.List.copyOf(deletedSubjects);
    }

    public void resetDeletions() {
        failNextDeletes.set(0);
        onNextDelete.set(null);
        deletedSubjects.clear();
    }

    @Override
    public VerifiedIdentity verify(String idToken) {
        if (TOKEN_EXPIRED.equals(idToken)) {
            throw new IdentityVerificationException(Reason.EXPIRED);
        }
        if (idToken == null) {
            throw new IdentityVerificationException(Reason.INVALID);
        }
        VerifiedIdentity identity = IDENTITIES.get(idToken);
        if (identity == null) {
            identity = withAuthTime(idToken);
        }
        if (identity == null) {
            identity = PHONE_IDENTITIES.get(idToken);
        }
        if (identity == null) {
            identity = session(idToken);
        }
        if (identity == null) {
            throw new IdentityVerificationException(Reason.INVALID);
        }
        return identity;
    }

    /** {@code <token §5>@<epoch giây>} ⇒ danh tính của token đó có {@code auth_time} (v1.1 §5, TASK-066). */
    private static VerifiedIdentity withAuthTime(String idToken) {
        int at = idToken.indexOf('@');
        if (at < 0) {
            return null;
        }
        VerifiedIdentity base = IDENTITIES.get(idToken.substring(0, at));
        if (base == null) {
            return null;
        }
        try {
            return base.withAuthTime(java.time.Instant.ofEpochSecond(Long.parseLong(idToken.substring(at + 1))));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private VerifiedIdentity session(String idToken) {
        int at = idToken.indexOf('@');
        String base = at < 0 ? idToken : idToken.substring(0, at);
        VerifiedIdentity s = PHONE_SESSIONS.get(base);
        if (s == null) {
            return null;
        }
        java.time.Instant iat;
        java.time.Instant customTokenIssuedAt = null;
        try {
            String suffix = at < 0 ? "" : idToken.substring(at + 1);
            int ct = suffix.indexOf('~');
            if (ct >= 0) {
                customTokenIssuedAt = java.time.Instant.ofEpochSecond(Long.parseLong(suffix.substring(ct + 1)));
                suffix = suffix.substring(0, ct);
            }
            iat = at < 0 ? java.time.Instant.now() : java.time.Instant.ofEpochSecond(Long.parseLong(suffix));
        } catch (NumberFormatException e) {
            return null;
        }
        // Token custom mang email, email_verified hiện tại của danh tính (TASK-045 FR-T045-8)
        String email = emails.getOrDefault(s.subject(), s.email());
        return new VerifiedIdentity(s.subject(), email, verifiedAtIdp.contains(s.subject()), s.signInMethod(),
                s.phoneNumber(), false, iat).withCustomTokenIssuedAt(customTokenIssuedAt);
    }

    // --- Số điện thoại (TASK-044) ---

    @Override
    public void attachPassword(String subject, String email, String password) {
        if (failNextAttach.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            throw new IdentityUnavailableException("mock IdP attach failure", null);
        }
        attachCalls.incrementAndGet();
        emails.put(subject, email);
        passwords.put(subject, password);
    }

    @Override
    public void detachPassword(String subject) {
        passwords.remove(subject);
    }

    @Override
    public void updatePassword(String subject, String password) {
        passwords.put(subject, password);
    }

    @Override
    public void revokeSessions(String subject) {
        revoked.add(subject);
    }

    @Override
    public String currentEmail(String subject) {
        if (failNextCurrentEmail.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            throw new IdentityUnavailableException("mock IdP getUser failure", null);
        }
        return emails.get(subject);
    }

    @Override
    public String createCustomToken(String subject, java.time.Instant issuedAt) {
        if (failNextCustomToken.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            throw new IdentityUnavailableException("mock IdP custom token failure", null);
        }
        lastCustomTokenSubject = subject;
        return CUSTOM_TOKEN;
    }

    @Override
    public void updateEmail(String subject, String email, boolean emailVerified) {
        if (failNextEmailUpdate.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            throw new IdentityUnavailableException("mock IdP updateEmail failure", null);
        }
        boolean taken = TAKEN_EMAIL.equalsIgnoreCase(email) || emails.entrySet().stream()
                .anyMatch(e -> !e.getKey().equals(subject) && e.getValue().equalsIgnoreCase(email));
        if (taken) {
            throw new EmailAlreadyInUseException("mock email exists");
        }
        emailUpdates.incrementAndGet();
        emails.put(subject, email);
        if (emailVerified) {
            verifiedAtIdp.add(subject);
        } else {
            verifiedAtIdp.remove(subject);
        }
        if (timeoutNextEmailUpdate.getAndSet(false)) {
            throw new IdentityUnavailableException("mock IdP updateEmail timeout", null);
        }
    }

    public void failNextCurrentEmail(int times) {
        failNextCurrentEmail.set(times);
    }

    public void failNextCustomToken(int times) {
        failNextCustomToken.set(times);
    }

    /** Lần đổi email kế tiếp vẫn đổi, nhưng báo quá hạn (TASK-185). */
    public void timeoutNextEmailUpdate() {
        timeoutNextEmailUpdate.set(true);
    }

    /** Email hiện tại của danh tính được cấp custom token gần nhất. */
    String emailOfLastCustomToken() {
        return lastCustomTokenSubject == null ? null : emails.get(lastCustomTokenSubject);
    }

    public int emailUpdateCount() {
        return emailUpdates.get();
    }

    public void failNextEmailUpdate(int times) {
        failNextEmailUpdate.set(times);
    }

    /** Dùng bởi {@link MockPasswordChecker}. */
    boolean checkPassword(String email, String password) {
        return emails.entrySet().stream()
                .filter(e -> e.getValue().equalsIgnoreCase(email))
                .anyMatch(e -> password != null && password.equals(passwords.get(e.getKey())));
    }

    public String passwordOf(String subject) {
        return passwords.get(subject);
    }

    public String emailOf(String subject) {
        return emails.get(subject);
    }

    public int attachCount() {
        return attachCalls.get();
    }

    public void failNextAttach(int times) {
        failNextAttach.set(times);
    }

    public java.util.Set<String> revokedSubjects() {
        return java.util.Set.copyOf(revoked);
    }

    /** Trả trạng thái số điện thoại về seed: {@code mock:phone-user} có email nội bộ + {@code mock-password-1}. */
    public void resetPhone() {
        passwords.clear();
        emails.clear();
        revoked.clear();
        attachCalls.set(0);
        failNextAttach.set(0);
        emailUpdates.set(0);
        failNextEmailUpdate.set(0);
        failNextCurrentEmail.set(0);
        failNextCustomToken.set(0);
        timeoutNextEmailUpdate.set(false);
        lastCustomTokenSubject = null;
        verifiedAtIdp.remove(PHONE_USER_SUB);
        verifiedAtIdp.remove(PHONE_NEW_SUB);
        emails.put(PHONE_USER_SUB, PHONE_USER_INTERNAL_EMAIL);
        passwords.put(PHONE_USER_SUB, PHONE_USER_PASSWORD);
    }
}
