package com.aitravelplanner.account.application;

import com.aitravelplanner.account.domain.AccountSnapshot;
import com.aitravelplanner.account.domain.EmailVerification;
import com.aitravelplanner.account.persistence.AccountEntity;
import com.aitravelplanner.account.persistence.AccountRepository;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.integrations.identity.AccountEmailSender;
import com.aitravelplanner.integrations.identity.ContactVerificationSender;
import com.aitravelplanner.integrations.identity.EmailAlreadyInUseException;
import com.aitravelplanner.integrations.identity.EmailRateLimitedException;
import com.aitravelplanner.integrations.identity.EmailRecipientNotFoundException;
import com.aitravelplanner.integrations.identity.EmailSendFailedException;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.IdentityUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Email liên hệ của tài khoản số điện thoại ({@code account-api.md} v1.3 §2.14, §2.15; ADR-E06 sửa 16/12/2026 P4;
 * TASK-045, TASK-185). Firebase chỉ gửi thư tới email đang gắn với người dùng, nên email của người dùng Firebase đổi theo email
 * liên hệ; gỡ thì về email nội bộ. Firebase huỷ mọi phiên khi email đổi, nên §2.14 trả {@code customToken} cấp sau khi
 * đổi để App mở lại phiên. Log không ghi email, token.
 */
@Service
public class ContactEmailService {

    private static final Logger log = LoggerFactory.getLogger(ContactEmailService.class);

    private final AccountRepository accounts;
    private final AccountService accountService;
    private final IdentityProvider identityProvider;
    private final AccountEmailSender sender;
    private final ContactVerificationSender contactSender;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ContactEmailService(AccountRepository accounts, AccountService accountService,
                               IdentityProvider identityProvider, AccountEmailSender sender,
                               ContactVerificationSender contactSender, TransactionTemplate tx, Clock clock) {
        this.accounts = accounts;
        this.accountService = accountService;
        this.identityProvider = identityProvider;
        this.sender = sender;
        this.contactSender = contactSender;
        this.tx = tx;
        this.clock = clock;
    }

    /** Email IdP trước khi đổi — để đổi ngược khi có lỗi sau khi IdP có thể đã đổi. */
    private record IdpEmail(String email, boolean verified) {
    }

    /** @param verificationEmailSent {@code null} khi không cần gửi thư. */
    public record Changed(String customToken, Boolean verificationEmailSent, AccountSnapshot account) {
        @Override
        public String toString() {
            return "Changed[account=" + account.id() + "]";
        }
    }

    /** §2.14 {@code PUT} — FR-T045-2, FR-T185-1 → FR-T185-5. */
    public Changed put(String subject, String email) {
        if (!AccountEmailService.isValidEmail(email)
                || email.toLowerCase(Locale.ROOT).endsWith(PhoneNumbers.INTERNAL_EMAIL_DOMAIN)) {
            throw new ApiException(ErrorCode.ACCOUNT_EMAIL_INVALID);
        }
        return change(subject, email);
    }

    /** §2.14 {@code DELETE} — FR-T045-3, FR-T185-1, FR-T185-4, FR-T185-5. */
    public Changed delete(String subject) {
        return change(subject, null);
    }

    /** @param email email mới; {@code null} ⇒ gỡ */
    private Changed change(String subject, String email) {
        AtomicReference<IdpEmail> toRestore = new AtomicReference<>();
        AtomicBoolean changed = new AtomicBoolean();
        AccountSnapshot account;
        try {
            account = tx.execute(s -> {
                AccountEntity a = lockPhoneAccount(subject);
                if (sameEmail(a.getContactEmail(), email)) {
                    align(subject, idpEmailOf(a));
                    return accountService.snapshot(a);
                }
                if (email != null && accounts.emailUsedByOther(a.getId(), email)) {
                    throw new ApiException(ErrorCode.ACCOUNT_CONTACT_EMAIL_IN_USE);
                }
                changed.set(true);
                changeEmail(subject, a, email, toRestore);
                return accountService.snapshot(a);
            });
        } catch (ApiException e) {
            throw e;
        } catch (EmailAlreadyInUseException e) {
            // IdP từ chối, chưa đổi gì, phiên còn. Khi gỡ thì email nội bộ bị chiếm: không phải lỗi người dùng sửa được
            throw new ApiException(email == null ? ErrorCode.COMMON_SERVICE_UNAVAILABLE
                    : ErrorCode.ACCOUNT_CONTACT_EMAIL_IN_USE);
        } catch (RuntimeException e) {
            restore(subject, toRestore.get());
            log.warn("contact email change failed ({})", e instanceof IdentityUnavailableException
                    ? e.getMessage() : e.getClass().getSimpleName());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        }
        if (changed.get()) {
            log.info("Contact email {} id={}", email == null ? "removed" : "set", account.id());
        }
        String customToken = customToken(subject);
        Boolean sent = changed.get() && email != null ? sendWithNewSession(customToken) : null;
        return new Changed(customToken, sent, account);
    }

    /**
     * Đổi ở IdP rồi lưu. Lỗi khi IdP đã đổi hoặc có thể đã đổi ⇒ đổi IdP về email cũ ngay, lúc còn giữ khoá dòng: request
     * khác của cùng tài khoản không chen vào giữa. {@code toRestore} còn giá trị ⇒ chỉ còn commit có thể lỗi.
     */
    private void changeEmail(String subject, AccountEntity account, String email, AtomicReference<IdpEmail> toRestore) {
        IdpEmail before = idpEmailOf(account);
        try {
            identityProvider.updateEmail(subject,
                    email == null ? PhoneNumbers.internalEmail(account.getPhoneNumber()) : email, false);
            if (email == null) {
                account.clearContactEmail(now());
            } else {
                account.setContactEmail(email, now());
            }
            accounts.saveAndFlush(account);
        } catch (EmailAlreadyInUseException e) {
            throw e;
        } catch (RuntimeException e) {
            restore(subject, before);
            throw e;
        }
        toRestore.set(before);
    }

    private static boolean sameEmail(String current, String email) {
        return current == null ? email == null : current.equalsIgnoreCase(email);
    }

    /** §2.15 — FR-T045-4. @return thời điểm gửi */
    public Instant resendVerification(String subject, String idToken) {
        AccountEntity account = tx.execute(s -> accounts.findByFirebaseUid(subject)
                .orElseThrow(() -> new ApiException(ErrorCode.ACCOUNT_NOT_REGISTERED)));
        requirePhone(account);
        if (account.getContactEmail() == null) {
            throw new ApiException(ErrorCode.ACCOUNT_CONTACT_EMAIL_NOT_SET);
        }
        if (account.getContactEmailVerification() == EmailVerification.VERIFIED
                || verifiedAtIdp(subject, account.getContactEmail())) {
            throw new ApiException(ErrorCode.ACCOUNT_EMAIL_ALREADY_VERIFIED);
        }
        send(idToken);
        return now();
    }

    private AccountEntity lockPhoneAccount(String subject) {
        AccountEntity account = accounts.lockByFirebaseUid(subject)
                .orElseThrow(() -> new ApiException(ErrorCode.ACCOUNT_NOT_REGISTERED));
        requirePhone(account);
        return account;
    }

    private static void requirePhone(AccountEntity account) {
        if (account.getPhoneNumber() == null) {
            throw new ApiException(ErrorCode.ACCOUNT_CONTACT_EMAIL_NOT_APPLICABLE);
        }
    }

    private static IdpEmail idpEmailOf(AccountEntity account) {
        if (account.getContactEmail() == null) {
            return new IdpEmail(PhoneNumbers.internalEmail(account.getPhoneNumber()), false);
        }
        return new IdpEmail(account.getContactEmail(),
                account.getContactEmailVerification() == EmailVerification.VERIFIED);
    }

    /** Đổi IdP về email cũ. Lỗi chỉ log: lần gọi §2.14 sau tự sửa (FR-T185-5). */
    private void restore(String subject, IdpEmail before) {
        if (before == null) {
            return;
        }
        try {
            align(subject, before);
        } catch (RuntimeException e) {
            log.error("contact email: IdP restore failed ({})", e.getClass().getSimpleName());
        }
    }

    /** Email ở IdP lệch với {@code expected} ⇒ sửa IdP. Đang khớp thì không ghi, vì mỗi lần ghi email IdP huỷ phiên. */
    private void align(String subject, IdpEmail expected) {
        if (expected.email().equalsIgnoreCase(identityProvider.currentEmail(subject))) {
            return;
        }
        try {
            identityProvider.updateEmail(subject, expected.email(), expected.verified());
        } catch (EmailAlreadyInUseException e) {
            throw new IdentityUnavailableException("IdP email differs and cannot be realigned", null);
        }
        log.warn("contact email: IdP email realigned");
    }

    private String customToken(String subject) {
        try {
            return identityProvider.createCustomToken(subject, now());
        } catch (IdentityUnavailableException e) {
            log.warn("contact email: custom token failed ({})", e.getMessage());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        }
    }

    /** Email đã lưu, nên gửi thư lỗi không làm request lỗi (FR-T185-3). */
    private boolean sendWithNewSession(String customToken) {
        try {
            contactSender.send(customToken);
            return true;
        } catch (IdentityUnavailableException | EmailRateLimitedException | EmailSendFailedException
                 | EmailRecipientNotFoundException e) {
            log.warn("contact verification email not sent: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Hỏi IdP; đã xác minh ⇒ cập nhật cột (người dùng vừa bấm liên kết). Email ở IdP khác email liên hệ (lần đổi trước lỗi
     * giữa chừng) ⇒ không tin trạng thái đó, không gửi thư (FR-T185-5).
     */
    private boolean verifiedAtIdp(String subject, String contactEmail) {
        boolean verified;
        try {
            if (!contactEmail.equalsIgnoreCase(identityProvider.currentEmail(subject))) {
                log.warn("contact email: IdP email differs, verification not sent");
                throw new ApiException(ErrorCode.ACCOUNT_EMAIL_SEND_FAILED);
            }
            verified = identityProvider.isEmailVerified(subject);
        } catch (IdentityUnavailableException e) {
            log.warn("identity lookup failed: {}", e.getMessage());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        }
        if (verified) {
            tx.executeWithoutResult(s -> accounts.findByFirebaseUid(subject)
                    .filter(a -> contactEmail.equalsIgnoreCase(a.getContactEmail()))
                    .ifPresent(a -> {
                        if (a.markContactEmailVerified(now())) {
                            accounts.save(a);
                        }
                    }));
        }
        return verified;
    }

    private void send(String idToken) {
        try {
            sender.sendEmailVerification(idToken);
        } catch (EmailRateLimitedException e) {
            throw new ApiException(ErrorCode.COMMON_RATE_LIMITED);
        } catch (EmailSendFailedException | EmailRecipientNotFoundException e) {
            log.warn("contact verification email failed: {}", e.getMessage());
            throw new ApiException(ErrorCode.ACCOUNT_EMAIL_SEND_FAILED);
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.SECONDS);
    }
}
