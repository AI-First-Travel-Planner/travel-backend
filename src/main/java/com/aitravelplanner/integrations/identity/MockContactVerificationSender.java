package com.aitravelplanner.integrations.identity;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * {@link ContactVerificationSender} mock ({@code account-api.md} v1.3 §5): ghi thư vào {@link MockAccountEmailSender} với
 * {@code target} là {@code customToken}. Email liên hệ {@code contact-mail-down@example.com} ⇒ gửi lỗi.
 */
public class MockContactVerificationSender implements ContactVerificationSender {

    public static final String MAIL_DOWN_EMAIL = "contact-mail-down@example.com";

    private final MockIdentityProvider identityProvider;
    private final AccountEmailSender mails;
    private final AtomicBoolean failNextExchange = new AtomicBoolean();

    public MockContactVerificationSender(MockIdentityProvider identityProvider, AccountEmailSender mails) {
        this.identityProvider = identityProvider;
        this.mails = mails;
    }

    @Override
    public void send(String customToken) {
        if (failNextExchange.getAndSet(false)) {
            throw new IdentityUnavailableException("mock IdP custom token exchange failure", null);
        }
        if (MAIL_DOWN_EMAIL.equalsIgnoreCase(identityProvider.emailOfLastCustomToken())) {
            throw new EmailSendFailedException("mock mail-down");
        }
        mails.sendEmailVerification(customToken);
    }

    public void failNextExchange() {
        failNextExchange.set(true);
    }

    public void reset() {
        failNextExchange.set(false);
    }
}
