package com.aitravelplanner.assistant.application;

import com.aitravelplanner.assistant.persistence.AssistantRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.IntSupplier;

/** Trả lời quá hạn hoặc bị ngắt ⇒ {@code failed}, hoàn lượt; dọn cuộc đã xoá và lượt cũ (TASK-073 FR-T073-6, TASK-077). */
@Component
public class AssistantMaintenance {

    private static final Logger log = LoggerFactory.getLogger(AssistantMaintenance.class);

    private final AssistantRepository repository;
    private final ReplyRunner runner;
    private final Clock clock;

    public AssistantMaintenance(AssistantRepository repository, ReplyRunner runner, Clock clock) {
        this.repository = repository;
        this.runner = runner;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.assistant.sweep-delay-ms:10000}",
            initialDelayString = "${app.assistant.sweep-delay-ms:10000}")
    public void scheduledSweep() {
        guarded("sweep", () -> sweep(clock.instant()));
    }

    /** Thread pool không giữ việc qua lần khởi động ⇒ không trả lời nào còn chạy. */
    @EventListener(ApplicationReadyEvent.class)
    public void recover() {
        guarded("recovery", () -> failPendingBefore(clock.instant()));
    }

    @Scheduled(fixedDelayString = "${app.assistant.cleanup-delay-ms:3600000}")
    public void scheduledCleanup() {
        guarded("cleanup", () -> cleanUp(clock.instant()));
    }

    /** @return số trả lời quá hạn */
    int sweep(Instant now) {
        return failPendingBefore(now.minus(AssistantRules.REPLY_TIMEOUT));
    }

    private int failPendingBefore(Instant cutoff) {
        List<UUID> stale = repository.pendingCreatedBefore(cutoff);
        stale.forEach(runner::fail);
        return stale.size();
    }

    /** @return số cuộc đã xoá hẳn */
    int cleanUp(Instant now) {
        repository.deleteQuotaBefore(AssistantRules.quotaDay(now).minusDays(AssistantRules.QUOTA_KEPT_DAYS));
        return repository.purgeDeletedBefore(now.minus(AssistantRules.PURGE_AFTER));
    }

    private static void guarded(String name, IntSupplier work) {
        try {
            int n = work.getAsInt();
            if (n > 0) {
                log.info("assistant {} count={}", name, n);
            }
        } catch (RuntimeException e) {
            log.warn("assistant {} failed error={}", name, e.getClass().getSimpleName());
        }
    }
}
