package com.aitravelplanner.account.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.account.domain.AccountSnapshot;
import com.aitravelplanner.account.domain.EmailVerification;
import com.aitravelplanner.account.persistence.AccountEntity;
import com.aitravelplanner.account.persistence.AccountRepository;
import com.aitravelplanner.account.persistence.ConsentEntity;
import com.aitravelplanner.account.persistence.ConsentRepository;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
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

    /** Thứ tự kiểm theo TASK-003 §6: đồng ý → phiên bản điều khoản → đã có tài khoản → tạo mới. */
    public CreateResult create(AuthenticatedIdentity identity, Boolean consentAccepted, String termsVersion) {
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
        // Danh tính Google còn mật khẩu (người khác đăng ký email trước, chưa có tài khoản ATP) ⇒ gỡ trước khi tạo
        // (TASK-066 FR-T066-2). Gỡ là chiều an toàn: tạo lỗi sau đó thì lần gọi lại chỉ còn tạo.
        Instant passwordRevokedAt = identity.signInMethod() == SignInMethod.GOOGLE && unlinkPassword(identity.subject())
                ? Instant.now().truncatedTo(ChronoUnit.SECONDS) : null;
        try {
            AccountSnapshot created = tx.execute(s -> insert(identity, termsVersion, passwordRevokedAt));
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

    public Optional<AccountRef> findRef(String subject) {
        return tx.execute(s -> accounts.findByFirebaseUid(subject).map(a -> new AccountRef(a.getId())));
    }

    private Optional<AccountSnapshot> findSnapshot(String subject) {
        return tx.execute(s -> accounts.findByFirebaseUid(subject).map(this::snapshot));
    }

    private AccountSnapshot insert(AuthenticatedIdentity identity, String termsVersion, Instant passwordRevokedAt) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        AccountEntity account = AccountEntity.create(null, identity.subject(), identity.email(),
                initialVerification(identity), identity.signInMethod(), now);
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
        return new AccountSnapshot(account.getId(), account.getEmail(), account.getPhoneNumber(),
                account.getSignInMethods(),
                account.getEmailVerification(), consent.getTermsVersion(), consent.getAcceptedAt(),
                account.getContactEmail(), account.getContactEmailVerification(), account.getCreatedAt());
    }
}
