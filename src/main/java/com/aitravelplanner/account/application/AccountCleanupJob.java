package com.aitravelplanner.account.application;

import com.aitravelplanner.account.persistence.AccountSessionStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;

/** Dọn mỗi giờ (TASK-017 FR-T017-7): token đã thu hồi quá hạn, nhật ký xoá quá {@code purge_after} (≤ 30 ngày). */
@Component
public class AccountCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(AccountCleanupJob.class);

    private final AccountSessionStore store;
    private final TransactionTemplate tx;
    private final Clock clock;

    public AccountCleanupJob(AccountSessionStore store, TransactionTemplate tx, Clock clock) {
        this.store = store;
        this.tx = tx;
        this.clock = clock;
    }

    @Scheduled(cron = "${app.account.cleanup-cron:0 17 * * * *}")
    public void run() {
        Instant now = clock.instant();
        Integer tokens = step("revoked tokens", () -> tx.execute(s -> store.deleteExpiredRevocations(now)));
        Integer logs = step("deletion logs", () -> tx.execute(s -> store.purgeDeletionLogs(now)));
        if ((tokens != null && tokens > 0) || (logs != null && logs > 0)) {
            log.info("account cleanup revokedTokens={} deletionLogs={}", tokens, logs);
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
