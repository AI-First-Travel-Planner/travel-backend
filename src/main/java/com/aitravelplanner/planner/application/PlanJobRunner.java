package com.aitravelplanner.planner.application;

import com.aitravelplanner.account.application.TravelProfileService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.domain.PlanJob;
import com.aitravelplanner.planner.domain.PlanJobSucceeded;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.RetainedActivity;
import com.aitravelplanner.planner.persistence.GenerationRunStore;
import com.aitravelplanner.planner.persistence.PlanJobRepository;
import com.aitravelplanner.planner.persistence.PlanOptionEntity;
import com.aitravelplanner.planner.persistence.PlanOptionRepository;
import com.aitravelplanner.trip.domain.Trip;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Chạy job tạo phương án trên thread pool (TASK-015 FR-T015-4, 5; ADR-E02 Decision 3). Mọi lần ghi có điều kiện theo
 * trạng thái: job đã bị xoá (xoá chuyến đi), đã quá giờ hoặc đã kết thúc thì kết quả về sau bị bỏ, không lỗi.
 * Không log đầu vào/đầu ra AI (AC-AI-04.5).
 */
@Component
public class PlanJobRunner {

    private static final Logger log = LoggerFactory.getLogger(PlanJobRunner.class);

    private final PlanJobRepository jobs;
    private final PlanOptionRepository options;
    private final PlanPipeline pipeline;
    private final TravelProfileService profiles;
    private final PlaceService places;
    private final PlanOptionSnapshotFactory snapshots;
    private final ThreadPoolTaskExecutor executor;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    /** Bản ghi chạy AI (TASK-037); không có bean (test lát cắt) ⇒ không lưu. */
    private GenerationRunStore generationRuns;
    /** Ngưỡng toàn job (⏳ OQ-22), tính từ lúc giao job, gồm thời gian chờ. Không final để IT đặt ngắn lại. */
    private Duration timeout;

    public PlanJobRunner(PlanJobRepository jobs, PlanOptionRepository options, PlanPipeline pipeline,
                         TravelProfileService profiles, PlaceService places, PlanOptionSnapshotFactory snapshots,
                         @Qualifier(PlannerExecutorConfig.PLAN_JOB_EXECUTOR) ThreadPoolTaskExecutor executor,
                         TransactionTemplate tx, Clock clock,
                         @Value("${app.planner.job-timeout-seconds:55}") long timeoutSeconds,
                         ApplicationEventPublisher events) {
        this.events = events;
        this.jobs = jobs;
        this.options = options;
        this.pipeline = pipeline;
        this.profiles = profiles;
        this.places = places;
        this.snapshots = snapshots;
        this.executor = executor;
        // Giao dịch độc lập cho mọi lần ghi của runner: có thể được gọi trong afterCommit của giao dịch tạo job
        // (executor từ chối) — khi đó REQUIRED sẽ "tham gia" giao dịch đã commit và lệnh ghi bị mất (review PR #22).
        this.tx = new TransactionTemplate(java.util.Objects.requireNonNull(tx.getTransactionManager()));
        this.tx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
        this.timeout = Duration.ofSeconds(timeoutSeconds);
    }

    /** Phương án đã sẵn sàng để lưu. */
    public record NewOption(int rank, String kind, String snapshotJson) {
    }

    /** Giao job cho thread pool; gọi sau khi giao dịch tạo job đã commit. */
    public void submit(UUID jobId, AccountRef account, Trip trip) {
        submit(jobId, account, trip, List.of());
    }

    /** Như trên, kèm hoạt động giữ lại đã chụp lúc tạo job (TASK-023). */
    public void submit(UUID jobId, AccountRef account, Trip trip, List<RetainedActivity> retained) {
        start(jobId, ended -> generate(jobId, account, trip, retained, ended), () -> { });
    }

    /** Như {@link #start(UUID, Function, Runnable)} với phần việc không cần biết job đã kết thúc hay chưa. */
    public void start(UUID jobId, Supplier<List<NewOption>> work, Runnable onFinished) {
        start(jobId, ended -> work.get(), onFinished);
    }

    /**
     * @param work       phần việc trả phương án (pipeline); chạy trên thread pool sau khi job chuyển {@code running};
     *                   tham số cho biết job đã quá giờ chưa (không phụ thuộc lệnh ghi CSDL)
     * @param onFinished gọi sau khi đã ghi kết quả (hoặc bỏ kết quả)
     */
    private void start(UUID jobId, Function<BooleanSupplier, List<NewOption>> work, Runnable onFinished) {
        CompletableFuture<List<NewOption>> future = new CompletableFuture<>();
        future.whenComplete((result, error) -> {
            try {
                finish(jobId, result, error);
            } finally {
                onFinished.run();
            }
        });
        try {
            executor.execute(() -> runClaimed(jobId, work, future));
        } catch (RejectedExecutionException e) { // gồm TaskRejectedException
            log.warn("plan job rejected, queue full jobId={}", jobId);
            fail(jobId, ErrorCode.PLANNER_INTERNAL_ERROR);
            onFinished.run();
            return;
        }
        future.orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    private void runClaimed(UUID jobId, Function<BooleanSupplier, List<NewOption>> work,
                            CompletableFuture<List<NewOption>> future) {
        try {
            Integer claimed = tx.execute(s -> jobs.markRunning(jobId, now()));
            if (claimed == null || claimed == 0) {
                throw new JobGoneException();
            }
            future.complete(work.apply(future::isDone));
        } catch (Throwable t) {
            future.completeExceptionally(t);
        }
    }

    private List<NewOption> generate(UUID jobId, AccountRef account, Trip trip, List<RetainedActivity> retained,
                                     BooleanSupplier ended) {
        PlanningInput input = PlanningInputFactory.from(trip, profiles.get(account), clock.instant(), retained);
        Map<UUID, Place> byId = new LinkedHashMap<>();
        input.destinationIds().forEach(d -> places.placesOf(d).forEach(p -> byId.put(p.id(), p)));
        input.retained().stream().filter(RetainedActivity::isCustom)
                .forEach(r -> byId.put(r.placeId(), r.customPlace()));
        PlanPipeline.PipelineResult result;
        try {
            result = pipeline.run(input,
                    stage -> tx.execute(s -> jobs.updateStage(jobId, stage.value())), UuidV7::next,
                    () -> requireRunning(jobId, ended));
        } catch (PlanGenerationException e) {
            saveRuns(jobId, e.runLog());
            throw e;
        }
        saveRuns(jobId, result.runLog());
        return result.options().stream()
                .map(o -> new NewOption(o.rank(), o.kind().value(), snapshots.toJson(o, input, byId)))
                .toList();
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setGenerationRuns(GenerationRunStore generationRuns) {
        this.generationRuns = generationRuns;
    }

    /** Lưu bản ghi chạy AI (FR-T037-4): lỗi ⇒ cảnh báo, job giữ kết quả. Không log nội dung bản ghi. */
    private void saveRuns(UUID jobId, GenerationRunLog runLog) {
        if (generationRuns == null || runLog == null || runLog.attempts().isEmpty()) {
            return;
        }
        try {
            tx.executeWithoutResult(s -> generationRuns.save(jobId, runLog));
        } catch (RuntimeException e) {
            log.warn("generation run not saved jobId={} error={}", jobId, e.getClass().getSimpleName());
        }
    }

    /** Job đã quá giờ, bị huỷ hoặc bị xoá ⇒ không gọi AI nữa, trả thread cho job khác (BUG-007). */
    private void requireRunning(UUID jobId, BooleanSupplier ended) {
        if (ended.getAsBoolean() || !jobs.existsByIdAndStatus(jobId, PlanJob.Status.RUNNING.value())) {
            throw new JobGoneException();
        }
    }

    private void finish(UUID jobId, List<NewOption> result, Throwable error) {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        if (cause == null) {
            Instant now = now();
            Boolean saved;
            try {
                saved = tx.execute(s -> {
                    if (jobs.markSucceeded(jobId, (short) result.size(), now) == 0) {
                        return false; // đã xoá, quá giờ hoặc kết thúc ⇒ bỏ kết quả
                    }
                    options.saveAll(result.stream()
                            .map(o -> PlanOptionEntity.of(UuidV7.next(), jobId, o.rank(), o.kind(), o.snapshotJson(),
                                    now))
                            .toList());
                    options.flush();
                    // Hộp thông báo ghi sau khi giao dịch này commit (TASK-068).
                    jobs.findById(jobId).ifPresent(j -> events.publishEvent(
                            new PlanJobSucceeded(jobId, j.getTripId(), result.size(), now)));
                    return true;
                });
            } catch (RuntimeException saveFailed) {
                // Giao dịch lưu kết quả đã rollback (cả markSucceeded lẫn phương án) ⇒ job còn running; ghi failed bằng
                // giao dịch độc lập, có điều kiện nên không ghi đè job đã huỷ hoặc đã xoá (BUG-004).
                log.error("plan job result not saved jobId={} error={}", jobId, saveFailed.getClass().getSimpleName());
                fail(jobId, ErrorCode.PLANNER_INTERNAL_ERROR);
                return;
            }
            log.info("plan job finished jobId={} status={} options={}", jobId,
                    Boolean.TRUE.equals(saved) ? "succeeded" : "dropped", result.size());
        } else if (cause instanceof JobGoneException) {
            log.info("plan job no longer active jobId={}", jobId);
        } else if (cause instanceof TimeoutException) {
            fail(jobId, ErrorCode.PLANNER_TIMEOUT);
        } else if (cause instanceof PlanGenerationException pge) {
            fail(jobId, ErrorCode.valueOf(pge.failure().code()));
        } else {
            log.error("plan job failed unexpectedly jobId={} error={}", jobId, cause.getClass().getSimpleName());
            fail(jobId, ErrorCode.PLANNER_INTERNAL_ERROR);
        }
    }

    /** Ghi {@code failed} có điều kiện ({@code queued}/{@code running}); CSDL không ghi được ⇒ để recovery lúc khởi động. */
    private void fail(UUID jobId, ErrorCode code) {
        try {
            Integer n = tx.execute(s -> jobs.markFailed(jobId, code.name(), now()));
            log.info("plan job failed jobId={} code={} updated={}", jobId, code.name(), n);
        } catch (RuntimeException dbDown) {
            log.error("plan job failure not recorded jobId={} code={} error={}", jobId, code.name(),
                    dbDown.getClass().getSimpleName());
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    /** Job không còn chờ hoặc chạy (đã xoá cùng chuyến đi, bị huỷ hoặc đã bị đánh dấu thất bại). */
    static final class JobGoneException extends RuntimeException {
        JobGoneException() {
            super(null, null, false, false);
        }
    }
}
