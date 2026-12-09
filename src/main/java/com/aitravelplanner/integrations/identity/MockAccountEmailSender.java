package com.aitravelplanner.integrations.identity;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/**
 * {@link AccountEmailSender} mock ({@code account-api.md} v0.3 §5, ADR-E07): không gửi thư thật, chỉ ghi lại.
 * {@code mock:mail-down} ⇒ {@link EmailSendFailedException}; {@link #failNextWith} cho test lỗi.
 */
public class MockAccountEmailSender implements AccountEmailSender {

    public enum Kind { PASSWORD_RESET, VERIFY_EMAIL }

    /** {@code target}: email (đặt lại) hoặc ID token (xác minh). */
    public record Sent(Kind kind, String target) {
    }

    private final List<Sent> sent = new CopyOnWriteArrayList<>();
    private final AtomicReference<RuntimeException> failNext = new AtomicReference<>();

    @Override
    public void sendPasswordReset(String email) {
        record(new Sent(Kind.PASSWORD_RESET, email));
    }

    @Override
    public void sendEmailVerification(String idToken) {
        if (MockIdentityProvider.TOKEN_MAIL_DOWN.equals(idToken)) {
            throw new EmailSendFailedException("mock mail-down");
        }
        record(new Sent(Kind.VERIFY_EMAIL, idToken));
    }

    private void record(Sent s) {
        RuntimeException failure = failNext.getAndSet(null);
        if (failure != null) {
            throw failure;
        }
        sent.add(s);
    }

    public void failNextWith(RuntimeException failure) {
        failNext.set(failure);
    }

    public List<Sent> sent() {
        return List.copyOf(sent);
    }

    public void reset() {
        sent.clear();
        failNext.set(null);
    }
}
