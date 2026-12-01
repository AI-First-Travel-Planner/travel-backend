package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.planner.persistence.PlanJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.temporal.ChronoUnit;

/**
 * Khởi động lại tiến trình ⇒ job {@code queued}/{@code running} thành {@code failed PLANNER_INTERNAL_ERROR}
 * (TASK-015 FR-T015-6, ADR-E02 §3) — thread pool không giữ việc qua lần khởi động, App thấy lỗi và cho tạo lại.
 */
@Component
public class PlanJobRecovery {

    private static final Logger log = LoggerFactory.getLogger(PlanJobRecovery.class);

    private final PlanJobRepository jobs;
    private final TransactionTemplate tx;
    private final Clock clock;

    /** Ngưỡng quét: thời hạn job + biên, để không đụng job còn trong hạn (OQ-22). */
    private final java.time.Duration staleAfter;

    public PlanJobRecovery(PlanJobRepository jobs, TransactionTemplate tx, Clock clock,
                           @org.springframework.beans.factory.annotation.Value("${app.planner.job-timeout-seconds:55}")
                           long timeoutSeconds) {
        this.jobs = jobs;
        this.tx = tx;
        this.clock = clock;
        this.staleAfter = java.time.Duration.ofSeconds(timeoutSeconds).plusMinutes(1);
    }

    /**
     * Quét định kỳ (BUG-004, review): job quá {@code job-timeout + 1 phút} mà vẫn {@code queued}/{@code running} — runner
     * không ghi được kết quả lẫn {@code failed} (CSDL lỗi) — thành {@code failed PLANNER_INTERNAL_ERROR}, để chuyến đi
     * không bị {@code 409} tới khi khởi động lại.
     */
    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1M")
    public int sweepStale() {
        java.time.Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Integer n = tx.execute(s -> jobs.failStale(ErrorCode.PLANNER_INTERNAL_ERROR.name(), now.minus(staleAfter), now));
        int count = n == null ? 0 : n;
        if (count > 0) {
            log.warn("stale plan jobs marked failed count={}", count);
        }
        return count;
    }

    @EventListener(ApplicationReadyEvent.class)
    public int recover() {
        Integer n = tx.execute(s -> jobs.failAllActive(ErrorCode.PLANNER_INTERNAL_ERROR.name(),
                clock.instant().truncatedTo(ChronoUnit.MICROS)));
        int count = n == null ? 0 : n;
        if (count > 0) {
            log.warn("plan jobs interrupted by restart marked failed count={}", count);
        }
        return count;
    }
}
