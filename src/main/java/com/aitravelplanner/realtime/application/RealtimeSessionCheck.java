package com.aitravelplanner.realtime.application;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.common.security.SessionGuard;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import com.aitravelplanner.integrations.identity.IdentityVerificationException;
import com.aitravelplanner.integrations.identity.IdentityVerificationException.Reason;
import com.aitravelplanner.integrations.identity.VerifiedIdentity;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Kiểm lại phiên của một kết nối bằng đúng cơ chế của Bearer ({@code realtime-api.md} v0.1 §1): lúc bắt tay, mỗi nhịp
 * ping và trước mỗi khung. Không kiểm được ⇒ {@link State#UNKNOWN}, không bao giờ coi là còn phiên.
 */
@Component
public class RealtimeSessionCheck {

    public enum State {
        ACTIVE,
        /** Token hết hạn, đã đăng xuất hoặc bị thu hồi. */
        SESSION_ENDED,
        /** Tài khoản đã xoá hoặc không còn. */
        ACCOUNT_GONE,
        UNKNOWN
    }

    private final IdentityProvider identities;
    private final SessionGuard sessions;
    private final AccountService accounts;

    public RealtimeSessionCheck(IdentityProvider identities, SessionGuard sessions, AccountService accounts) {
        this.identities = identities;
        this.sessions = sessions;
        this.accounts = accounts;
    }

    public State stateOf(String token, UUID accountId) {
        try {
            VerifiedIdentity identity = identities.verify(token);
            return switch (sessions.statusOf(token, identity)) {
                case TOKEN_REVOKED, SIGN_IN_METHOD_NOT_ALLOWED -> State.SESSION_ENDED;
                case IDENTITY_DELETED -> State.ACCOUNT_GONE;
                case ACTIVE -> accounts.findRef(identity.subject()).filter(a -> a.id().equals(accountId)).isPresent()
                        ? State.ACTIVE : State.ACCOUNT_GONE;
            };
        } catch (IdentityVerificationException e) {
            return e.reason() == Reason.UNAVAILABLE ? State.UNKNOWN : State.SESSION_ENDED;
        } catch (RuntimeException e) {
            return State.UNKNOWN;
        }
    }

    /**
     * Hai token của cùng một tài khoản có thuộc cùng một lần đăng nhập: cùng token, hoặc cùng {@code auth_time} (giữ
     * nguyên khi làm mới). Token không còn đọc được ⇒ {@code false}: {@link #stateOf} sẽ dừng nó.
     */
    boolean isSameSignIn(String token, String other) {
        if (token.equals(other)) {
            return true;
        }
        try {
            Instant signedInAt = identities.verify(token).authTime();
            return signedInAt != null && signedInAt.equals(identities.verify(other).authTime());
        } catch (RuntimeException e) {
            return false;
        }
    }
}
