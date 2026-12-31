package com.aitravelplanner.account.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.account.domain.AccountSnapshot;
import com.aitravelplanner.account.domain.DisplayNames;
import com.aitravelplanner.account.domain.EmailVerification;
import com.aitravelplanner.account.persistence.AccountEntity;
import com.aitravelplanner.account.persistence.AccountRepository;
import com.aitravelplanner.account.persistence.ConsentEntity;
import com.aitravelplanner.account.persistence.ConsentRepository;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.security.AuthenticatedIdentity;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.IdentityUnavailableException;
import com.aitravelplanner.integrations.identity.SignInMethod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * Tài khoản ATP gắn 1-1 với {@code sub} của IdP ({@code account-api.md} §1.1).
 * Transaction gọi qua {@link TransactionTemplate} để bắt được vi phạm UNIQUE khi hai request tạo cùng lúc
 * mà không làm hỏng transaction đang dùng.
 */
@Service
public class AccountService {

    public record CreateResult(AccountSnapshot account, boolean created) {
    }

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    private final AccountRepository accounts;
    private final ConsentRepository consents;
    private final LegalProperties legal;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;
    private final IdentityProvider identityProvider;

    public AccountService(AccountRepository accounts, ConsentRepository consents, LegalProperties legal,
                          TransactionTemplate tx, ApplicationEventPublisher events, IdentityProvider identityProvider) {
        this.accounts = accounts;
        this.consents = consents;
        this.legal = legal;
        this.tx = tx;
        this.events = events;
        this.identityProvider = identityProvider;
    }

    /**
     * Thứ tự kiểm theo TASK-003 §6: đồng ý → phiên bản điều khoản → đã có tài khoản → tên hiển thị (TASK-067, chỉ khi tạo
     * mới) → tạo mới.
     */
    public CreateResult create(AuthenticatedIdentity identity, Boolean consentAccepted, String termsVersion,
                               DisplayNames.Input displayName) {
        if (!Boolean.TRUE.equals(consentAccepted)) {
            throw new ApiException(ErrorCode.ACCOUNT_CONSENT_REQUIRED);
        }
        if (!legal.termsVersion().equals(termsVersion)) {
            throw new ApiException(ErrorCode.ACCOUNT_TERMS_VERSION_OUTDATED);
        }
        Optional<AccountSnapshot> existing = findSnapshot(identity.subject());
        if (existing.isPresent()) {
            return new CreateResult(existing.get(), false);
        }
        if (identity.signInMethod() == SignInMethod.PHONE_PASSWORD) {
            // Tài khoản số chỉ tạo qua §2.11 (account-api v1.0, TASK-044); token custom không có tài khoản là bất thường
            throw new ApiException(ErrorCode.AUTH_TOKEN_INVALID);
        }
        String name = initialName(identity, displayName);
        // Danh tính Google còn mật khẩu (người khác đăng ký email trước, chưa có tài khoản ATP) ⇒ gỡ trước khi tạo
        // (TASK-066 FR-T066-2). Gỡ là chiều an toàn: tạo lỗi sau đó thì lần gọi lại chỉ còn tạo.
        Instant passwordRevokedAt = identity.signInMethod() == SignInMethod.GOOGLE && unlinkPassword(identity.subject())
                ? Instant.now().truncatedTo(ChronoUnit.SECONDS) : null;
        try {
            AccountSnapshot created = tx.execute(s -> insert(identity, termsVersion, name, passwordRevokedAt));
            log.info("Account created id={}", created.id());
            events.publishEvent(new AccountCreatedEvent(created.id(), created.emailVerification()));
            return new CreateResult(created, true);
        } catch (DataIntegrityViolationException concurrentCreate) {
            // Request khác cùng sub vừa tạo trước (AC-F01.6) ⇒ trả tài khoản đó. Request này đã gỡ mật khẩu mà request
            // kia thì không (gỡ sau nên nhận false) ⇒ ghi mốc vào tài khoản đó (review TASK-066).
            if (passwordRevokedAt != null) {
                tx.executeWithoutResult(s -> accounts.findByFirebaseUid(identity.subject()).ifPresent(a -> {
                    if (a.getPasswordSessionsValidAfter() == null
                            || a.getPasswordSessionsValidAfter().isBefore(passwordRevokedAt)) {
                        a.revokePasswordSessionsBefore(passwordRevokedAt);
                        accounts.save(a);
                    }
                }));
            }
            return new CreateResult(findSnapshot(identity.subject()).orElseThrow(() -> concurrentCreate), false);
        }
    }

    /**
     * Tên lúc tạo tài khoản ({@code account-api.md} v1.2 §2.2, FR-T067-2): email bắt buộc gửi; Google gửi thì dùng, không
     * gửi thì lấy claim {@code name}. Không có tên hợp lệ ⇒ {@code 422 COMMON_VALIDATION_FAILED}.
     */
    private static String initialName(AuthenticatedIdentity identity, DisplayNames.Input input) {
        DisplayNames.Input in = input == null ? DisplayNames.Input.ABSENT : input;
        String name = identity.signInMethod() == SignInMethod.GOOGLE && !in.given()
                ? DisplayNames.fromClaim(identity.displayName()) : in.normalized();
        if (name == null) {
            throw invalidDisplayName();
        }
        return name;
    }

    /** {@code PATCH /me} (§2.16, FR-T067-4). */
    public AccountSnapshot rename(AccountRef account, DisplayNames.Input input) {
        String name = input == null ? null : input.normalized();
        if (name == null) {
            throw invalidDisplayName();
        }
        return tx.execute(s -> {
            AccountEntity entity = accounts.findById(account.id())
                    .orElseThrow(() -> new ApiException(ErrorCode.ACCOUNT_NOT_REGISTERED));
            if (entity.rename(name, Instant.now().truncatedTo(ChronoUnit.SECONDS))) {
                accounts.save(entity);
            }
            return snapshot(entity);
        });
    }

    /**
     * Module {@code community} ghi tên ({@code PUT /community/me/profile}, FR-T067-7): {@code name} đã chuẩn hoá bằng
     * {@link DisplayNames#normalize}. Gọi trong giao dịch đang mở thì tham gia giao dịch đó.
     */
    public void renameAccount(java.util.UUID accountId, String name) {
        String normalized = DisplayNames.normalize(name);
        if (normalized == null) {
            throw invalidDisplayName();
        }
        tx.executeWithoutResult(s -> accounts.findById(accountId).ifPresent(a -> {
            if (a.rename(normalized, Instant.now().truncatedTo(ChronoUnit.SECONDS))) {
                accounts.save(a);
            }
        }));
    }

    /** Tên hiển thị theo lô cho module khác (rule 03 luật 4); id không có tài khoản thì không có trong kết quả. */
    public java.util.Map<java.util.UUID, String> displayNames(java.util.Collection<java.util.UUID> accountIds) {
        java.util.Map<java.util.UUID, String> out = new java.util.HashMap<>();
        if (accountIds.isEmpty()) {
            return out;
        }
        tx.executeWithoutResult(s -> accounts.findDisplayNames(accountIds)
                .forEach(row -> out.put((java.util.UUID) row[0], (String) row[1])));
        return out;
    }

    /**
     * Giữ các tài khoản này không bị xoá tới hết giao dịch đang mở, cho module khác sắp ghi dòng trỏ tới họ.
     * @return người còn tài khoản
     */
    public java.util.Set<java.util.UUID> holdExisting(java.util.Collection<java.util.UUID> accountIds) {
        return accountIds.isEmpty() ? java.util.Set.of()
                : tx.execute(s -> new java.util.HashSet<>(accounts.holdExisting(accountIds)));
    }

    /** Một người; {@code null} khi chưa đặt tên hoặc không có tài khoản. */
    public String displayName(java.util.UUID accountId) {
        return displayNames(java.util.List.of(accountId)).get(accountId);
    }

    private static ApiException invalidDisplayName() {
        return new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, java.util.Map.of(ApiError.DETAIL_FIELD_ERRORS,
                java.util.List.of(displayNameFieldError())));
    }

    /** Lỗi trường {@code displayName} (§3.4), dùng chung cho §2.2, §2.11, §2.16. */
    public static FieldErrorItem displayNameFieldError() {
        return new FieldErrorItem("displayName", ErrorCode.COMMON_VALIDATION_FAILED.name(),
                ErrorCode.COMMON_VALIDATION_FAILED.messageVi());
    }

    /** {@code GET /me}: đồng bộ trạng thái xác minh và phương thức đăng nhập từ token rồi trả tài khoản. */
    public AccountSnapshot getAndSync(AuthenticatedIdentity identity) {
        return tx.execute(s -> {
            AccountEntity account = accounts.findByFirebaseUid(identity.subject())
                    .orElseThrow(() -> new ApiException(ErrorCode.ACCOUNT_NOT_REGISTERED));
            Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
            boolean changed = mergeGoogleIntoUnverified(identity, account, now);
            changed |= identity.emailVerified() && account.markEmailVerified(now);
            if (signInMethodAllowed(identity, account)) {
                changed |= account.addSignInMethod(identity.signInMethod(), now);
            }
            // Email liên hệ đã xác minh: token mang email đó với email_verified (TASK-045 FR-T045-5)
            if (identity.emailVerified() && account.getContactEmail() != null && identity.email() != null
                    && account.getContactEmail().equalsIgnoreCase(identity.email())) {
                changed |= account.markContactEmailVerified(now);
            }
            if (changed) {
                accounts.save(account);
            }
            return snapshot(account);
        });
    }

    /**
     * Google gộp vào tài khoản email chưa xác minh (TASK-066 FR-T066-1, AC-F04.5 sửa 18/12/2026): gỡ mật khẩu ở IdP, bỏ
     * {@code email_password}, thu hồi phiên mật khẩu mở trước lúc gỡ. Điều kiện đọc từ CSDL, không từ kết quả gỡ: lần
     * thử lại sau commit lỗi vẫn ghi được dù IdP đã gỡ. IdP lỗi ⇒ 503, giao dịch rollback.
     */
    private boolean mergeGoogleIntoUnverified(AuthenticatedIdentity identity, AccountEntity account, Instant now) {
        if (identity.signInMethod() != SignInMethod.GOOGLE
                || account.getEmailVerification() != EmailVerification.UNVERIFIED
                || !account.getSignInMethods().contains(SignInMethod.EMAIL_PASSWORD)) {
            return false;
        }
        unlinkPassword(identity.subject());
        account.removeSignInMethod(SignInMethod.EMAIL_PASSWORD, now);
        account.revokePasswordSessionsBefore(now);
        log.info("Google merged into unverified email account id={}: password unlinked", account.getId());
        return true;
    }

    /**
     * Token mật khẩu chỉ thêm lại {@code email_password} khi đăng nhập sau mốc gỡ (TASK-066): request mang phiên cũ đã qua
     * kiểm phiên ngay trước khi giao dịch gộp commit không được thêm lại (review TASK-066).
     */
    private static boolean signInMethodAllowed(AuthenticatedIdentity identity, AccountEntity account) {
        Instant mark = account.getPasswordSessionsValidAfter();
        return identity.signInMethod() != SignInMethod.EMAIL_PASSWORD || mark == null
                || (identity.authTime() != null && identity.authTime().isAfter(mark));
    }

    private boolean unlinkPassword(String subject) {
        try {
            return identityProvider.unlinkPassword(subject);
        } catch (IdentityUnavailableException e) {
            log.warn("IdP unlink password failed ({})", e.getMessage());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        }
    }

    /** Tài khoản ATP có tồn tại không — module khác gọi thay vì đọc bảng {@code account} (rule 03 luật 4). */
    public boolean exists(java.util.UUID accountId) {
        return Boolean.TRUE.equals(tx.execute(s -> accounts.existsById(accountId)));
    }

    /** Danh tính đăng nhập của tài khoản, để xoá khoá idempotency của họ (TASK-213). */
    public Optional<String> subjectOf(java.util.UUID accountId) {
        return tx.execute(s -> accounts.findById(accountId).map(AccountEntity::getFirebaseUid));
    }

    public Optional<AccountRef> findRef(String subject) {
        return tx.execute(s -> accounts.findByFirebaseUid(subject).map(a -> new AccountRef(a.getId())));
    }

    private Optional<AccountSnapshot> findSnapshot(String subject) {
        return tx.execute(s -> accounts.findByFirebaseUid(subject).map(this::snapshot));
    }

    private AccountSnapshot insert(AuthenticatedIdentity identity, String termsVersion, String name,
                                   Instant passwordRevokedAt) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        AccountEntity account = AccountEntity.create(null, identity.subject(), identity.email(),
                initialVerification(identity), identity.signInMethod(), now);
        account.rename(name, now);
        if (passwordRevokedAt != null) {
            account.revokePasswordSessionsBefore(passwordRevokedAt);
        }
        accounts.saveAndFlush(account);
        consents.saveAndFlush(ConsentEntity.create(account.getId(), termsVersion, now));
        return snapshot(account);
    }

    static EmailVerification initialVerification(AuthenticatedIdentity identity) {
        if (identity.signInMethod() == SignInMethod.GOOGLE) {
            return EmailVerification.NOT_REQUIRED;
        }
        return identity.emailVerified() ? EmailVerification.VERIFIED : EmailVerification.UNVERIFIED;
    }

    /** Đọc trạng thái tài khoản cho module {@code account} (TASK-044). */
    AccountSnapshot snapshot(AccountEntity account) {
        ConsentEntity consent = consents.findFirstByAccountIdOrderByAcceptedAtDesc(account.getId())
                .orElseThrow(() -> new IllegalStateException("Account without consent: " + account.getId()));
        return new AccountSnapshot(account.getId(), account.getDisplayName(), account.getEmail(), account.getPhoneNumber(),
                account.getSignInMethods(),
                account.getEmailVerification(), consent.getTermsVersion(), consent.getAcceptedAt(),
                account.getContactEmail(), account.getContactEmailVerification(), account.getCreatedAt());
    }
}
