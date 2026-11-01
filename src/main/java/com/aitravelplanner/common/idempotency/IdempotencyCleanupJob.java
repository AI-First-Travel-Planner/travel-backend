package com.aitravelplanner.common.idempotency;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Dọn khoá quá hạn mỗi giờ (ADR-E02 Decision 1: việc định kỳ bằng {@code @Scheduled}, một instance). */
@Component
@EnableScheduling
public class IdempotencyCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyCleanupJob.class);

    private final IdempotencyService service;

    public IdempotencyCleanupJob(IdempotencyService service) {
        this.service = service;
    }

    @Scheduled(cron = "${app.idempotency.cleanup-cron:0 7 * * * *}")
    public void deleteExpiredKeys() {
        int deleted = service.deleteExpired();
        if (deleted > 0) {
            log.info("Deleted {} expired idempotency keys", deleted);
        }
    }
}
