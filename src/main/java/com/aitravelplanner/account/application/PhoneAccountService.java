package com.aitravelplanner.account.application;

import com.aitravelplanner.account.domain.AccountSnapshot;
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
import com.aitravelplanner.integrations.identity.PasswordCheckLockedException;
import com.aitravelplanner.integrations.identity.PasswordChecker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tài khoản số điện thoại + mật khẩu ({@code account-api.md} v1.0 §2.11–2.13, ADR-E06 sửa 16/12/2026 P1–P3, TASK-044).
 * Mật khẩu chỉ chuyển cho IdP, không lưu, không log. Số điện thoại của đăng ký, đặt lại lấy từ token đã kiểm.
 */
@Service
public class PhoneAccountService {

    /** Kết quả §2.11–2.13: custom token cho {@code signInWithCustomToken} + tài khoản. */
    public record SignedIn(String customToken, AccountSnapshot account) {

        @Override
        public String toString() {
            return "SignedIn[account=" + account.id() + "]";
        }
    }

    static final int PASSWORD_MIN = 8;
    static final int PASSWORD_MAX = 128;
    /** IdP tự khoá ({@code TOO_MANY_ATTEMPTS_TRY_LATER}) ⇒ coi như khoá 15 phút (FR-T044-9). */
    static final long IDP_LOCK_SECONDS = 900;

    private static final Logger log = LoggerFactory.getLogger(PhoneAccountService.class);

    private final AccountRepository accounts;
    private final ConsentRepository consents;
    private final AccountService accountService;
    private final LegalProperties legal;
    private final IdentityProvider identityProvider;
    private final PasswordChecker passwords;
    private final SignInAttempts attempts;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PhoneAccountService(AccountRepository accounts, ConsentRepository consents, AccountService accountService,
                               LegalProperties legal, IdentityProvider identityProvider, PasswordChecker passwords,
                               SignInAttempts attempts, TransactionTemplate tx, Clock clock) {
        this.accounts = accounts;
        this.consents = consents;
        this.accountService = accountService;
        this.legal = legal;
        this.identityProvider = identityProvider;
        this.passwords = passwords;
        this.attempts = attempts;
        this.tx = tx;
        this.clock = clock;
    }

    /** §2.11 — thứ tự kiểm theo FR-T044-5. */
    public SignedIn register(AuthenticatedIdentity identity, String password, Boolean consentAccepted,
                             String termsVersion, com.aitravelplanner.account.domain.DisplayNames.Input displayName) {
        if (!identity.otp()) {
            throw new ApiException(ErrorCode.AUTH_TOKEN_INVALID);
        }
        String phone = identity.phoneNumber();
        if (!PhoneNumbers.isSupported(phone)) {
            throw new ApiException(ErrorCode.ACCOUNT_PHONE_NOT_SUPPORTED);
        }
        List<FieldErrorItem> errors = new ArrayList<>();
        if (!validLength(password)) {
            errors.add(passwordLength("password"));
        }
        // Tên hiển thị bắt buộc (v1.2, TASK-067 FR-T067-3), gom chung lỗi trường của form
        String name = displayName == null ? null : displayName.normalized();
        if (name == null) {
            errors.add(AccountService.displayNameFieldError());
        }
        if (!Boolean.TRUE.equals(consentAccepted)) {
            errors.add(new FieldErrorItem("consent.accepted", ErrorCode.ACCOUNT_CONSENT_REQUIRED.name(),
                    ErrorCode.ACCOUNT_CONSENT_REQUIRED.messageVi()));
        }
        if (!errors.isEmpty()) {
            throw invalid(errors);
        }
        if (!legal.termsVersion().equals(termsVersion)) {
            throw new ApiException(ErrorCode.ACCOUNT_TERMS_VERSION_OUTDATED);
        }
        Boolean taken = tx.execute(s -> accounts.findByFirebaseUid(identity.subject()).isPresent()
                || accounts.findByPhoneNumber(phone).isPresent());
        if (Boolean.TRUE.equals(taken)) {
            throw new ApiException(ErrorCode.ACCOUNT_PHONE_ALREADY_REGISTERED);
        }
        AtomicBoolean attached = new AtomicBoolean();
        AccountSnapshot created;
        try {
            created = tx.execute(s -> {
                Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
                AccountEntity account = AccountEntity.createPhone(null, identity.subject(), phone, now);
                account.rename(name, now);
                accounts.saveAndFlush(account);
                consents.saveAndFlush(ConsentEntity.create(account.getId(), termsVersion, now));
                // Chèn trước, gắn mật khẩu sau: request song song cùng số chờ UNIQUE rồi nhận 409, không đổi mật khẩu
                identityProvider.attachPassword(identity.subject(), PhoneNumbers.internalEmail(phone), password);
                attached.set(true);
                return accountService.snapshot(account);
            });
        } catch (DataIntegrityViolationException concurrent) {
            throw new ApiException(ErrorCode.ACCOUNT_PHONE_ALREADY_REGISTERED);
        } catch (IdentityUnavailableException e) {
            log.warn("phone registration: IdP attach failed ({})", e.getMessage());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        } catch (RuntimeException commitFailed) {
            if (attached.get()) {
                identityProvider.detachPassword(identity.subject());
            }
            log.warn("phone registration: transaction failed ({})", commitFailed.getClass().getSimpleName());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        }
        log.info("Phone account created id={}", created.id());
        return new SignedIn(customToken(identity.subject()), created);
    }

    /** §2.12 — thứ tự kiểm theo FR-T044-6. */
    public SignedIn signIn(String rawPhone, String password) {
        String phone = PhoneNumbers.normalize(rawPhone);
        if (phone == null) {
            throw new ApiException(ErrorCode.ACCOUNT_PHONE_NOT_SUPPORTED);
        }
        Optional<Duration> locked = tx.execute(s -> attempts.lockedFor(phone));
        if (locked != null && locked.isPresent()) {
            throw lockedError(Math.max(1, (locked.get().toMillis() + 999) / 1000));
        }
        Optional<AccountEntity> account = password == null || password.isEmpty() || password.length() > PASSWORD_MAX
                ? Optional.empty()
                : tx.execute(s -> accounts.findByPhoneNumber(phone));
        if (account == null || account.isEmpty()) {
            throw failure(phone);
        }
        String subject = account.get().getFirebaseUid();
        boolean ok;
        try {
            String email = identityProvider.currentEmail(subject);
            ok = email != null && passwords.check(email, password);
        } catch (PasswordCheckLockedException e) {
            throw lockedError(IDP_LOCK_SECONDS);
        } catch (IdentityUnavailableException e) {
            log.warn("phone sign-in: IdP unavailable ({})", e.getMessage());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        }
        if (!ok) {
            throw failure(phone);
        }
        AccountSnapshot snapshot = tx.execute(s -> {
            attempts.reset(phone);
            return accountService.snapshot(accounts.findById(account.get().getId()).orElseThrow());
        });
        return new SignedIn(customToken(subject), snapshot);
    }

    /** §2.13 — FR-T044-8. */
    public SignedIn resetPassword(AuthenticatedIdentity identity, String newPassword) {
        if (!identity.otp()) {
            throw new ApiException(ErrorCode.AUTH_TOKEN_INVALID);
        }
        if (!validLength(newPassword)) {
            throw invalid(List.of(passwordLength("newPassword")));
        }
        Optional<AccountEntity> found = tx.execute(s -> accounts.findByFirebaseUid(identity.subject())
                .filter(a -> a.getPhoneNumber() != null));
        if (found == null || found.isEmpty()) {
            throw new ApiException(ErrorCode.ACCOUNT_NOT_REGISTERED);
        }
        try {
            identityProvider.updatePassword(identity.subject(), newPassword);
            identityProvider.revokeSessions(identity.subject());
        } catch (IdentityUnavailableException e) {
            log.warn("phone password reset: IdP failed ({})", e.getMessage());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        }
        AccountSnapshot snapshot = tx.execute(s -> {
            AccountEntity account = accounts.findById(found.get().getId()).orElseThrow(
                    () -> new ApiException(ErrorCode.ACCOUNT_NOT_REGISTERED));
            account.revokeSessionsBefore(clock.instant().truncatedTo(ChronoUnit.SECONDS));
            accounts.save(account);
            attempts.reset(account.getPhoneNumber());
            return accountService.snapshot(account);
        });
        log.info("Phone account password reset id={}", snapshot.id());
        return new SignedIn(customToken(identity.subject()), snapshot);
    }

    private String customToken(String subject) {
        try {
            return identityProvider.createCustomToken(subject, clock.instant().truncatedTo(ChronoUnit.SECONDS));
        } catch (IdentityUnavailableException e) {
            log.warn("custom token failed ({})", e.getMessage());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        }
    }

    /** Ghi một lần sai rồi trả lỗi chung (không tiết lộ số đã đăng ký). */
    private ApiException failure(String phone) {
        tx.executeWithoutResult(s -> attempts.recordFailure(phone));
        return new ApiException(ErrorCode.AUTH_INVALID_CREDENTIALS);
    }

    private static ApiException lockedError(long retryAfterSeconds) {
        return new ApiException(ErrorCode.AUTH_SIGN_IN_LOCKED, Map.of(), retryAfterSeconds);
    }

    private static boolean validLength(String password) {
        return password != null && password.length() >= PASSWORD_MIN && password.length() <= PASSWORD_MAX;
    }

    private static FieldErrorItem passwordLength(String field) {
        return new FieldErrorItem(field, ErrorCode.ACCOUNT_PASSWORD_LENGTH_INVALID.name(),
                ErrorCode.ACCOUNT_PASSWORD_LENGTH_INVALID.messageVi());
    }

    private static ApiException invalid(List<FieldErrorItem> errors) {
        return new ApiException(ErrorCode.ACCOUNT_REGISTRATION_INVALID, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
    }
}
