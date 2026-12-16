package com.aitravelplanner.account.application;

import com.aitravelplanner.account.domain.AccountSnapshot;
import com.aitravelplanner.account.domain.EmailVerification;
import com.aitravelplanner.account.persistence.AccountEntity;
import com.aitravelplanner.account.persistence.AccountRepository;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.integrations.identity.AccountEmailSender;
import com.aitravelplanner.integrations.identity.EmailRateLimitedException;
import com.aitravelplanner.integrations.identity.EmailRecipientNotFoundException;
import com.aitravelplanner.integrations.identity.EmailSendFailedException;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.IdentityUnavailableException;
import com.aitravelplanner.integrations.identity.SignInMethod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Thư xác minh email, đặt lại mật khẩu ({@code account-api.md} v0.3 §2.2, §2.4, §2.5; TASK-034). Backend kiểm điều
 * kiện, IdP gửi thư (ADR-E06 sửa 09/12/2026). Gọi IdP ngoài giao dịch. Log không ghi email, token.
 */
@Service
public class AccountEmailService {

    static final int EMAIL_MAX_LENGTH = 254;
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Logger log = LoggerFactory.getLogger(AccountEmailService.class);

    private final AccountRepository accounts;
    private final IdentityProvider identity;
    private final AccountEmailSender sender;
    private final TransactionTemplate tx;
    private final Clock clock;

    public AccountEmailService(AccountRepository accounts, IdentityProvider identity, AccountEmailSender sender,
                               TransactionTemplate tx, Clock clock) {
        this.accounts = accounts;
        this.identity = identity;
        this.sender = sender;
        this.tx = tx;
        this.clock = clock;
    }

    private record Target(String subject, String email, EmailVerification verification, List<SignInMethod> methods) {

        static Target of(AccountEntity a) {
            return new Target(a.getFirebaseUid(), a.getEmail(), a.getEmailVerification(), a.getSignInMethods());
        }
    }

    /** §2.5 (FR-T034-4). */
    public void requestPasswordReset(String email) {
        if (!isValidEmail(email)) {
            throw new ApiException(ErrorCode.ACCOUNT_EMAIL_INVALID);
        }
        Target target = tx.execute(s -> accounts.findByEmailIgnoreCase(email).stream().findFirst()
                .map(Target::of).orElse(null));
        if (target == null) {
            throw resetNotAvailable("not_found");
        }
        if (!target.methods().contains(SignInMethod.EMAIL_PASSWORD)) {
            throw resetNotAvailable("google_only");
        }
        if (target.verification() == EmailVerification.UNVERIFIED && !verifiedAtIdp(target.subject())) {
            throw resetNotAvailable("email_unverified");
        }
        try {
            sender.sendPasswordReset(target.email());
        } catch (EmailRecipientNotFoundException e) {
            throw resetNotAvailable("not_found");
        } catch (EmailRateLimitedException e) {
            throw new ApiException(ErrorCode.COMMON_RATE_LIMITED);
        } catch (EmailSendFailedException e) {
            log.warn("password reset email failed: {}", e.getMessage());
            throw new ApiException(ErrorCode.ACCOUNT_EMAIL_SEND_FAILED);
        }
    }

    /** §2.4 (FR-T034-5). @return thời điểm gửi */
    public Instant resendVerification(String subject, String idToken) {
        Target target = tx.execute(s -> accounts.findByFirebaseUid(subject).map(Target::of).orElse(null));
        if (target == null) {
            throw new ApiException(ErrorCode.ACCOUNT_NOT_REGISTERED);
        }
        if (target.verification() == EmailVerification.NOT_REQUIRED) {
            throw new ApiException(ErrorCode.ACCOUNT_EMAIL_VERIFICATION_NOT_REQUIRED);
        }
        if (target.verification() == EmailVerification.VERIFIED || verifiedAtIdp(subject)) {
            throw new ApiException(ErrorCode.ACCOUNT_EMAIL_ALREADY_VERIFIED);
        }
        try {
            sender.sendEmailVerification(idToken);
        } catch (EmailRateLimitedException e) {
            throw new ApiException(ErrorCode.COMMON_RATE_LIMITED);
        } catch (EmailSendFailedException | EmailRecipientNotFoundException e) {
            log.warn("verification email failed: {}", e.getMessage());
            throw new ApiException(ErrorCode.ACCOUNT_EMAIL_SEND_FAILED);
        }
        return clock.instant().truncatedTo(ChronoUnit.SECONDS);
    }

    /** §2.2 (FR-T034-6): sau khi tạo tài khoản email chưa xác minh; lỗi gửi không làm hỏng việc tạo. */
    public void sendAfterSignUp(AccountSnapshot account, String idToken) {
        if (account.emailVerification() != EmailVerification.UNVERIFIED
                || !account.signInMethods().contains(SignInMethod.EMAIL_PASSWORD)) {
            return;
        }
        try {
            sender.sendEmailVerification(idToken);
        } catch (RuntimeException e) {
            log.warn("verification email after sign-up failed accountId={}: {}", account.id(),
                    e.getClass().getSimpleName());
        }
    }

    /** Hỏi IdP; đã xác minh ⇒ cập nhật tài khoản (người dùng vừa xác minh trên trình duyệt). */
    private boolean verifiedAtIdp(String subject) {
        boolean verified;
        try {
            verified = identity.isEmailVerified(subject);
        } catch (IdentityUnavailableException e) {
            log.warn("identity lookup failed: {}", e.getMessage());
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        }
        if (verified) {
            Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
            tx.executeWithoutResult(s -> accounts.findByFirebaseUid(subject).ifPresent(a -> {
                if (a.markEmailVerified(now)) {
                    accounts.save(a);
                }
            }));
        }
        return verified;
    }

    /** Định dạng email của §2.5, dùng lại cho email liên hệ (TASK-045). */
    static boolean isValidEmail(String email) {
        return email != null && !email.isBlank() && email.length() <= EMAIL_MAX_LENGTH && EMAIL.matcher(email).matches();
    }

    private static ApiException resetNotAvailable(String reason) {
        return new ApiException(ErrorCode.ACCOUNT_PASSWORD_RESET_NOT_AVAILABLE, Map.of("reason", reason));
    }
}
