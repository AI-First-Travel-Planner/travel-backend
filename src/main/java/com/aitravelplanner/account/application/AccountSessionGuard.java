package com.aitravelplanner.account.application;

import com.aitravelplanner.account.persistence.AccountSessionStore;
import com.aitravelplanner.common.security.Sha256;
import com.aitravelplanner.common.security.SessionGuard;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * {@code account} implement {@link SessionGuard} (TASK-017): một truy vấn mỗi request — token đã đăng xuất, hoặc danh
 * tính đã xoá tài khoản.
 */
@Component
public class AccountSessionGuard implements SessionGuard {

    private final AccountSessionStore store;
    private final Clock clock;

    public AccountSessionGuard(AccountSessionStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Override
    public Status statusOf(String token, String subject) {
        AccountSessionStore.SessionFlags f = store.flags(Sha256.hex(token), Sha256.hex(subject), clock.instant());
        if (f.tokenRevoked()) {
            return Status.TOKEN_REVOKED;
        }
        return f.identityDeleted() ? Status.IDENTITY_DELETED : Status.ACTIVE;
    }
}
