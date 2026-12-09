package com.aitravelplanner.planner.application;

import com.aitravelplanner.planner.persistence.GenerationRunStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/** Xoá bản ghi chạy AI quá hạn mỗi giờ (TASK-037 FR-T037-5, AC-AI-04.2; ADR-E02 Decision 1). */
@Component
@EnableScheduling
public class GenerationRunCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(GenerationRunCleanupJob.class);

    private final GenerationRunStore store;
    private final Clock clock;
    private final Duration retention;

    public GenerationRunCleanupJob(GenerationRunStore store, Clock clock,
                                   @Value("${app.planner.generation-run-retention-days:30}") int retentionDays) {
        this.store = store;
        this.clock = clock;
        this.retention = Duration.ofDays(retentionDays);
    }

    @Scheduled(cron = "${app.planner.generation-run-cleanup-cron:0 37 * * * *}")
    public int deleteExpired() {
        int deleted = store.deleteCreatedBefore(clock.instant().minus(retention));
        if (deleted > 0) {
            log.info("Deleted {} expired generation runs", deleted);
        }
        return deleted;
    }
}
