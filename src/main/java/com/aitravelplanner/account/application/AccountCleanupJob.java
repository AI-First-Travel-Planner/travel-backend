package com.aitravelplanner.account.application;

import com.aitravelplanner.account.persistence.AccountSessionStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;

/**
 * Dọn mỗi giờ (TASK-017 FR-T017-7): token đã thu hồi quá hạn, nhật ký xoá quá {@code purge_after} (≤ 30 ngày), bộ đếm
 * sai mật khẩu cũ (TASK-044).
 */
@Component
public class AccountCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(AccountCleanupJob.class);

    private final AccountSessionStore store;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final SignInAttempts attempts;

    public AccountCleanupJob(AccountSessionStore store, TransactionTemplate tx, Clock clock, SignInAttempts attempts) {
        this.attempts = attempts;
        this.store = store;
        this.tx = tx;
        this.clock = clock;
    }

    @Scheduled(cron = "${app.account.cleanup-cron:0 17 * * * *}")
    public void run() {
        Instant now = clock.instant();
        Integer tokens = step("revoked tokens", () -> tx.execute(s -> store.deleteExpiredRevocations(now)));
        Integer logs = step("deletion logs", () -> tx.execute(s -> store.purgeDeletionLogs(now)));
        // Bộ đếm sai mật khẩu không đổi quá 24 giờ, không còn khoá (TASK-044 FR-T044-7)
        Integer counters = step("sign-in attempts", () -> tx.execute(s -> attempts.deleteStale()));
        if ((tokens != null && tokens > 0) || (logs != null && logs > 0) || (counters != null && counters > 0)) {
            log.info("account cleanup revokedTokens={} deletionLogs={} signInAttempts={}", tokens, logs, counters);
        }
    }

    /** Mỗi bước độc lập: một bước lỗi không chặn bước kia (review TASK-017). */
    private static Integer step(String name, java.util.function.Supplier<Integer> work) {
        try {
            return work.get();
        } catch (RuntimeException e) {
            log.warn("account cleanup step failed: {} ({})", name, e.getClass().getSimpleName());
            return 0;
        }
    }
}
