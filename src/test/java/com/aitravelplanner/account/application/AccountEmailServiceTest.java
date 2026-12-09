package com.aitravelplanner.account.application;

import com.aitravelplanner.account.domain.EmailVerification;
import com.aitravelplanner.account.persistence.AccountEntity;
import com.aitravelplanner.account.persistence.AccountRepository;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.integrations.identity.EmailRateLimitedException;
import com.aitravelplanner.integrations.identity.EmailRecipientNotFoundException;
import com.aitravelplanner.integrations.identity.MockAccountEmailSender;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.integrations.identity.SignInMethod;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** TASK-034 §10 TC-15, TC-16 — trạng thái xác minh đọc lại từ IdP; lỗi adapter map sang mã contract. */
class AccountEmailServiceTest {

    static final String SUB = "mock-user-unverified";
    static final String EMAIL = "user-unverified@example.com";
    static final String TOKEN = MockIdentityProvider.TOKEN_USER_UNVERIFIED;
    static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");

    AccountRepository accounts;
    MockIdentityProvider identity;
    MockAccountEmailSender sender;
    AccountEmailService service;
    AccountEntity account;

    @BeforeEach
    void setUp() {
        accounts = mock(AccountRepository.class);
        identity = new MockIdentityProvider();
        sender = new MockAccountEmailSender();
        TransactionTemplate tx = new TransactionTemplate(mock(PlatformTransactionManager.class));
        service = new AccountEmailService(accounts, identity, sender, tx, Clock.fixed(NOW, ZoneOffset.UTC));
        account = AccountEntity.create(UUID.randomUUID(), SUB, EMAIL, EmailVerification.UNVERIFIED,
                SignInMethod.EMAIL_PASSWORD, NOW.minusSeconds(3600));
        when(accounts.findByEmailIgnoreCase(EMAIL)).thenReturn(List.of(account));
        when(accounts.findByFirebaseUid(SUB)).thenReturn(Optional.of(account));
        when(accounts.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void tc15_reset_unverifiedLocally_verifiedAtIdp_sendsAndMarksVerified() {
        identity.markVerifiedAtIdp(SUB);

        service.requestPasswordReset(EMAIL);

        assertThat(sender.sent()).containsExactly(
                new MockAccountEmailSender.Sent(MockAccountEmailSender.Kind.PASSWORD_RESET, EMAIL));
        assertThat(account.getEmailVerification()).isEqualTo(EmailVerification.VERIFIED);
    }

    @Test
    void tc15_resend_unverifiedLocally_verifiedAtIdp_409AlreadyVerifiedAndMarks() {
        identity.markVerifiedAtIdp(SUB);

        assertThatThrownBy(() -> service.resendVerification(SUB, TOKEN))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.ACCOUNT_EMAIL_ALREADY_VERIFIED);
        assertThat(sender.sent()).isEmpty();
        assertThat(account.getEmailVerification()).isEqualTo(EmailVerification.VERIFIED);
    }

    @Test
    void resend_unverified_returnsSentAt() {
        assertThat(service.resendVerification(SUB, TOKEN)).isEqualTo(NOW);
        assertThat(sender.sent()).containsExactly(
                new MockAccountEmailSender.Sent(MockAccountEmailSender.Kind.VERIFY_EMAIL, TOKEN));
    }

    @Test
    void tc16_rateLimited_429() {
        sender.failNextWith(new EmailRateLimitedException("TOO_MANY_ATTEMPTS_TRY_LATER"));

        assertThatThrownBy(() -> service.resendVerification(SUB, TOKEN))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.COMMON_RATE_LIMITED);
    }

    @Test
    void tc16_reset_recipientMissingAtIdp_409NotFound() {
        account.markEmailVerified(NOW);
        sender.failNextWith(new EmailRecipientNotFoundException("EMAIL_NOT_FOUND"));

        assertThatThrownBy(() -> service.requestPasswordReset(EMAIL))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException api = (ApiException) e;
                    assertThat(api.code()).isEqualTo(ErrorCode.ACCOUNT_PASSWORD_RESET_NOT_AVAILABLE);
                    assertThat((Object) api.details().get("reason")).isEqualTo("not_found");
                });
    }

    @Test
    void reset_mergedGoogleAndPassword_notRequired_sends() {
        AccountEntity merged = AccountEntity.create(UUID.randomUUID(), "sub-merged", "m@example.com",
                EmailVerification.NOT_REQUIRED, SignInMethod.GOOGLE, NOW);
        merged.addSignInMethod(SignInMethod.EMAIL_PASSWORD, NOW);
        when(accounts.findByEmailIgnoreCase("m@example.com")).thenReturn(List.of(merged));

        service.requestPasswordReset("m@example.com");

        assertThat(sender.sent()).hasSize(1);
    }
}
