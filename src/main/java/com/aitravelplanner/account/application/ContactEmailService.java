package com.aitravelplanner.account.application;

import com.aitravelplanner.account.domain.AccountSnapshot;
import com.aitravelplanner.account.domain.EmailVerification;
import com.aitravelplanner.account.persistence.AccountEntity;
import com.aitravelplanner.account.persistence.AccountRepository;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.integrations.identity.AccountEmailSender;
import com.aitravelplanner.integrations.identity.EmailAlreadyInUseException;
import com.aitravelplanner.integrations.identity.EmailRateLimitedException;
import com.aitravelplanner.integrations.identity.EmailRecipientNotFoundException;
import com.aitravelplanner.integrations.identity.EmailSendFailedException;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.IdentityUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Email liên hệ của tài khoản số điện thoại ({@code account-api.md} v1.0 §2.14, §2.15; ADR-E06 sửa 16/12/2026 P4;
 * TASK-045). Firebase chỉ gửi thư tới email đang gắn với người dùng, nên email của người dùng Firebase đổi theo email
 * liên hệ; gỡ thì về email nội bộ. Log không ghi email, token.
 */
@Service
public class ContactEmailService {

    private static final Logger log = LoggerFactory.getLogger(ContactEmailService.class);

    private final AccountRepository accounts;
    private final AccountService accountService;
    private final IdentityProvider identityProvider;
    private final AccountEmailSender sender;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ContactEmailService(AccountRepository accounts, AccountService accountService,
                               IdentityProvider identityProvider, AccountEmailSender sender, TransactionTemplate tx,
                               Clock clock) {
        this.accounts = accounts;
        this.accountService = accountService;
        this.identityProvider = identityProvider;
        this.sender = sender;
        this.tx = tx;
        this.clock = clock;
    }

    /** Email IdP trước khi đổi — để đổi ngược khi giao dịch lỗi sau khi IdP đã đổi. */
    private record IdpEmail(String email, boolean verified) {
    }

    /** §2.14 {@code PUT} — FR-T045-2. */
    public AccountSnapshot put(String subject, String email, String idToken) {
        if (!AccountEmailService.isValidEmail(email)
                || email.toLowerCase(Locale.ROOT).endsWith(PhoneNumbers.INTERNAL_EMAIL_DOMAIN)) {
            throw new ApiException(ErrorCode.ACCOUNT_EMAIL_INVALID);
        }
        AtomicReference<IdpEmail> previous = new AtomicReference<>();
        AtomicReference<String> unchanged = new AtomicReference<>();
        AccountSnapshot result;
        try {
            result = tx.execute(s -> {
                AccountEntity account = lockPhoneAccount(subject);
                if (account.getContactEmail() != null && account.getContactEmail().equalsIgnoreCase(email)) {
                    unchanged.set("same");
                    return accountService.snapshot(account);
                }
                if (accounts.emailUsedByOther(account.getId(), email)) {
                    throw new ApiException(ErrorCode.ACCOUNT_CONTACT_EMAIL_IN_USE);
                }
                IdpEmail before = idpEmailOf(account);
                identityProvider.updateEmail(subject, email, false);
                previous.set(before);
                account.setContactEmail(email, now());
                accounts.saveAndFlush(account);
                return accountService.snapshot(account);
            });
        } catch (EmailAlreadyInUseException e) {
            throw new ApiException(ErrorCode.ACCOUNT_CONTACT_EMAIL_IN_USE);
        } catch (IdentityUnavailableException e) {
            log.warn("contact email: IdP update failed ({})", e.getMessage());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        } catch (ApiException e) {
            throw e;
        } catch (DataIntegrityViolationException e) {
            restore(subject, previous.get());
            throw new ApiException(ErrorCode.ACCOUNT_CONTACT_EMAIL_IN_USE);
        } catch (RuntimeException e) {
            restore(subject, previous.get());
            log.warn("contact email: transaction failed ({})", e.getClass().getSimpleName());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        }
        if (unchanged.get() == null) {
            log.info("Contact email set id={}", result.id());
            send(idToken);
        }
        return result;
    }

    /** §2.14 {@code DELETE} — FR-T045-3. */
    public AccountSnapshot delete(String subject) {
        AtomicReference<IdpEmail> previous = new AtomicReference<>();
        try {
            return tx.execute(s -> {
                AccountEntity account = lockPhoneAccount(subject);
                if (account.getContactEmail() == null) {
                    return accountService.snapshot(account);
                }
                IdpEmail before = idpEmailOf(account);
                identityProvider.updateEmail(subject, PhoneNumbers.internalEmail(account.getPhoneNumber()), false);
                previous.set(before);
                account.clearContactEmail(now());
                accounts.saveAndFlush(account);
                log.info("Contact email removed id={}", account.getId());
                return accountService.snapshot(account);
            });
        } catch (ApiException e) {
            throw e;
        } catch (IdentityUnavailableException | EmailAlreadyInUseException e) {
            log.warn("contact email removal: IdP update failed ({})", e.getClass().getSimpleName());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        } catch (RuntimeException e) {
            restore(subject, previous.get());
            log.warn("contact email removal: transaction failed ({})", e.getClass().getSimpleName());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        }
    }

    /** §2.15 — FR-T045-4. @return thời điểm gửi */
    public Instant resendVerification(String subject, String idToken) {
        AccountEntity account = tx.execute(s -> accounts.findByFirebaseUid(subject)
                .orElseThrow(() -> new ApiException(ErrorCode.ACCOUNT_NOT_REGISTERED)));
        requirePhone(account);
        if (account.getContactEmail() == null) {
            throw new ApiException(ErrorCode.ACCOUNT_CONTACT_EMAIL_NOT_SET);
        }
        if (account.getContactEmailVerification() == EmailVerification.VERIFIED || verifiedAtIdp(subject)) {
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

    /** Giao dịch lỗi sau khi IdP đã đổi ⇒ đổi IdP về email cũ. Lỗi chỉ log. */
    private void restore(String subject, IdpEmail before) {
        if (before == null) {
            return;
        }
        try {
            identityProvider.updateEmail(subject, before.email(), before.verified());
        } catch (RuntimeException e) {
            log.error("contact email: IdP restore failed ({})", e.getClass().getSimpleName());
        }
    }

    /** Hỏi IdP; đã xác minh ⇒ cập nhật cột (người dùng vừa bấm liên kết). */
    private boolean verifiedAtIdp(String subject) {
        boolean verified;
        try {
            verified = identityProvider.isEmailVerified(subject);
        } catch (IdentityUnavailableException e) {
            log.warn("identity lookup failed: {}", e.getMessage());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        }
        if (verified) {
            tx.executeWithoutResult(s -> accounts.findByFirebaseUid(subject).ifPresent(a -> {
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
