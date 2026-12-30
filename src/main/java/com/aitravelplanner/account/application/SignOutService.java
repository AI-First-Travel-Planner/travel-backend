package com.aitravelplanner.account.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.account.persistence.AccountSessionStore;
import com.aitravelplanner.common.security.Sha256;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Đăng xuất ({@code account-api.md} §2.6, FR-BE-06, TASK-017): thu hồi đúng token đang trình — thiết bị khác không bị
 * ảnh hưởng, dữ liệu không bị xoá. Chỉ lưu SHA-256 của token.
 */
@Service
public class SignOutService {

    /** ID token Firebase sống tối đa 1 giờ ⇒ giữ dấu băm 1 giờ là không ngắn hơn {@code exp} (TASK-017 §11). */
    static final Duration MAX_TOKEN_LIFETIME = Duration.ofHours(1);

    private final AccountSessionStore store;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public SignOutService(AccountSessionStore store, TransactionTemplate tx, Clock clock,
                          ApplicationEventPublisher events) {
        this.store = store;
        this.tx = tx;
        this.clock = clock;
        this.events = events;
    }

    /** @return thời điểm đăng xuất (UTC, mili-giây) */
    public Instant signOut(AccountRef account, String token) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        tx.executeWithoutResult(s -> {
            store.revoke(Sha256.hex(token), account.id(), now.plus(MAX_TOKEN_LIFETIME));
            events.publishEvent(new SignedOutEvent(account.id(), token));
        });
        return now;
    }
}
