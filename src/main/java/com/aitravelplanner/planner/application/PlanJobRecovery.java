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

    public PlanJobRecovery(PlanJobRepository jobs, TransactionTemplate tx, Clock clock) {
        this.jobs = jobs;
        this.tx = tx;
        this.clock = clock;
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
