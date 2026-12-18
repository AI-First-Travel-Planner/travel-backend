package com.aitravelplanner.account.persistence;

import com.aitravelplanner.account.domain.EmailVerification;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.integrations.identity.SignInMethod;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Bảng {@code account} (V2, V17). Không có cột mật khẩu (AC-F01.4). {@link #toString()} không in PII. */
// Chỉ UPDATE cột đổi: PATCH /me đổi tên không bị GET /me lưu bản cũ ghi đè (review TASK-067)
@org.hibernate.annotations.DynamicUpdate
@Entity
@Table(name = "account")
public class AccountEntity implements Persistable<UUID> {

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(name = "firebase_uid", nullable = false, length = 128)
    private String firebaseUid;

    /** {@code null} = tài khoản số điện thoại (V17, TASK-044). */
    @Column(length = 254)
    private String email;

    @Column(name = "phone_number", length = 16)
    private String phoneNumber;

    /** Email liên hệ của tài khoản số (V18, TASK-045); {@code null} khi chưa có. */
    @Column(name = "contact_email", length = 254)
    private String contactEmail;

    /** {@code verified}·{@code unverified}; {@code null} cùng lúc với {@link #contactEmail}. */
    @Column(name = "contact_email_verification", length = 16)
    private String contactEmailVerification;

    @Column(name = "email_verification", nullable = false, length = 16)
    private String emailVerification;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "sign_in_methods", nullable = false, columnDefinition = "varchar(32)[]")
    private String[] signInMethods;

    @Column(name = "sessions_valid_after", columnDefinition = "timestamptz")
    private Instant sessionsValidAfter;

    /** TASK-066: token {@code password} có {@code auth_time} không sau mốc này bị thu hồi. */
    @Column(name = "email_sign_in_valid_after", columnDefinition = "timestamptz")
    private Instant passwordSessionsValidAfter;

    /** Tên hiển thị, PII (TASK-067). {@code null} = tài khoản tạo trước V33 chưa đặt tên. */
    @Column(name = "display_name", length = 50)
    private String displayName;

    @Column(name = "created_at", nullable = false, columnDefinition = "timestamptz")
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, columnDefinition = "timestamptz")
    private Instant updatedAt;

    @Transient
    private boolean isNew;

    protected AccountEntity() {
    }

    public static AccountEntity create(UUID id, String firebaseUid, String email, EmailVerification verification,
                                       SignInMethod signInMethod, Instant now) {
        AccountEntity a = new AccountEntity();
        a.id = id == null ? UuidV7.next() : id;
        a.firebaseUid = firebaseUid;
        a.email = email;
        a.emailVerification = verification.value();
        a.signInMethods = new String[]{signInMethod.value()};
        a.createdAt = now;
        a.updatedAt = now;
        a.isNew = true;
        return a;
    }

    /** @return true nếu có thay đổi cần lưu */
    public boolean markEmailVerified(Instant now) {
        if (EmailVerification.fromValue(emailVerification) != EmailVerification.UNVERIFIED) {
            return false;
        }
        this.emailVerification = EmailVerification.VERIFIED.value();
        this.updatedAt = now;
        return true;
    }

    /** @return true nếu có thay đổi cần lưu */
    public boolean addSignInMethod(SignInMethod method, Instant now) {
        Set<String> methods = new LinkedHashSet<>(Arrays.asList(signInMethods));
        if (!methods.add(method.value())) {
            return false;
        }
        this.signInMethods = methods.toArray(String[]::new);
        this.updatedAt = now;
        return true;
    }

    /** Tài khoản số điện thoại + mật khẩu ({@code account-api.md} v1.0 §2.11, TASK-044). */
    public static AccountEntity createPhone(UUID id, String firebaseUid, String phoneNumber, Instant now) {
        AccountEntity a = create(id, firebaseUid, null, EmailVerification.NOT_REQUIRED, SignInMethod.PHONE_PASSWORD, now);
        a.phoneNumber = phoneNumber;
        return a;
    }

    /** @return true nếu có thay đổi cần lưu (TASK-066) */
    public boolean removeSignInMethod(SignInMethod method, Instant now) {
        Set<String> methods = new LinkedHashSet<>(Arrays.asList(signInMethods));
        if (!methods.remove(method.value())) {
            return false;
        }
        this.signInMethods = methods.toArray(String[]::new);
        this.updatedAt = now;
        return true;
    }

    /** Thu hồi phiên mật khẩu đăng nhập không sau {@code at} — Google gộp vào email chưa xác minh (TASK-066). */
    public void revokePasswordSessionsBefore(Instant at) {
        this.passwordSessionsValidAfter = at;
        this.updatedAt = at;
    }

    /** Thu hồi mọi phiên phát trước {@code at} (§2.13). */
    public void revokeSessionsBefore(Instant at) {
        this.sessionsValidAfter = at;
        this.updatedAt = at;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public String getFirebaseUid() {
        return firebaseUid;
    }

    public String getEmail() {
        return email;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public String getDisplayName() {
        return displayName;
    }

    /** Đặt tên đã chuẩn hoá ({@code DisplayNames}). @return true nếu có thay đổi cần lưu */
    public boolean rename(String name, Instant now) {
        if (java.util.Objects.equals(displayName, name)) {
            return false;
        }
        this.displayName = name;
        this.updatedAt = now;
        return true;
    }

    /** {@code null} khi chưa có email liên hệ. */
    public EmailVerification getContactEmailVerification() {
        return contactEmailVerification == null ? null : EmailVerification.fromValue(contactEmailVerification);
    }

    /** Đặt email liên hệ mới, chưa xác minh (§2.14). */
    public void setContactEmail(String email, Instant now) {
        this.contactEmail = email;
        this.contactEmailVerification = EmailVerification.UNVERIFIED.value();
        this.updatedAt = now;
    }

    /** Gỡ email liên hệ (§2.14 {@code DELETE}). */
    public void clearContactEmail(Instant now) {
        this.contactEmail = null;
        this.contactEmailVerification = null;
        this.updatedAt = now;
    }

    /** @return true nếu đổi từ {@code unverified} sang {@code verified} */
    public boolean markContactEmailVerified(Instant now) {
        if (!EmailVerification.UNVERIFIED.value().equals(contactEmailVerification)) {
            return false;
        }
        this.contactEmailVerification = EmailVerification.VERIFIED.value();
        this.updatedAt = now;
        return true;
    }

    public EmailVerification getEmailVerification() {
        return EmailVerification.fromValue(emailVerification);
    }

    public List<SignInMethod> getSignInMethods() {
        return Arrays.stream(signInMethods).map(SignInMethod::fromValue).toList();
    }

    public Instant getSessionsValidAfter() {
        return sessionsValidAfter;
    }

    public Instant getPasswordSessionsValidAfter() {
        return passwordSessionsValidAfter;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    @Override
    public String toString() {
        return "AccountEntity[id=" + id + "]";
    }
}
