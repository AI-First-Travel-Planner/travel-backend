package com.aitravelplanner.planner.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.planner.domain.PlanJob;
import com.aitravelplanner.planner.domain.RetainedActivity;
import com.aitravelplanner.planner.persistence.PlanJobEntity;
import com.aitravelplanner.planner.persistence.PlanJobRepository;
import com.aitravelplanner.planner.persistence.PlanOptionRepository;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Tạo và đọc job tạo phương án ({@code itinerary-api.md} §2.1, §2.2; TASK-015 FR-T015-1 → 3). Đọc chuyến đi qua
 * {@link TripService} (kiểm chủ sở hữu, rule 03 luật 4), không đọc thẳng bảng {@code trip}.
 */
@Service
public class PlanJobService {

    private static final Logger log = LoggerFactory.getLogger(PlanJobService.class);

    private final TripService trips;
    private final PlanJobRepository jobs;
    private final PlanOptionRepository options;
    private final PlanJobRunner runner;
    private final PlannerItineraryPort itineraries;
    private final TransactionTemplate tx;
    private final TransactionTemplate requiresNew;
    private final Clock clock;

    public PlanJobService(TripService trips, PlanJobRepository jobs, PlanOptionRepository options,
                          PlanJobRunner runner, PlannerItineraryPort itineraries, TransactionTemplate tx,
                          Clock clock) {
        this.trips = trips;
        this.jobs = jobs;
        this.options = options;
        this.runner = runner;
        this.itineraries = itineraries;
        this.tx = tx;
        this.requiresNew = new TransactionTemplate(java.util.Objects.requireNonNull(tx.getTransactionManager()));
        this.requiresNew.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    /**
     * Xoá phương án chờ chọn của job trước + tạo job {@code queued} trong một giao dịch, rồi giao runner sau khi commit.
     * Đã có job đang chạy (unique một phần ở CSDL) ⇒ {@code 409 PLANNER_JOB_ALREADY_RUNNING} + {@code activeJobId}.
     */
    public PlanJob create(AccountRef account, String tripId) {
        UUID jobId = UuidV7.next();
        record Created(PlanJob job, Trip trip, List<RetainedActivity> retained) {
        }
        Created created;
        try {
            created = tx.execute(s -> {
                // Khoá dòng chuyến đi tới khi giao dịch tạo job commit và đọc lại trong khoá (BUG-005): PATCH đang ghi
                // ⇒ chờ PATCH commit rồi đọc bản mới; PATCH tới sau ⇒ chờ job commit rồi huỷ job (trip_changed).
                Trip trip = trips.lockForPlanning(account, tripId);
                UUID running = jobs.findActiveByTripId(trip.id()).map(PlanJobEntity::getId).orElse(null);
                if (running != null) {
                    throw new ApiException(ErrorCode.PLANNER_JOB_ALREADY_RUNNING, Map.of("activeJobId", running));
                }
                options.deleteByTripId(trip.id());
                // Chụp hoạt động giữ lại trong khoá chuyến đi (TASK-023 FR-T023-1): đã có lịch trình ⇒ regenerate.
                Optional<List<RetainedActivity>> saved = itineraries.retainedFor(trip.id());
                PlanJob.Kind kind = saved.isPresent() ? PlanJob.Kind.REGENERATE : PlanJob.Kind.INITIAL;
                PlanJob job = jobs.saveAndFlush(PlanJobEntity.queued(jobId, trip.id(), kind,
                        clock.instant().truncatedTo(ChronoUnit.MICROS))).toDomain();
                return new Created(job, trip, saved.orElse(List.of()));
            });
        } catch (DataIntegrityViolationException e) {
            // Thua cuộc đua với request khác: giao dịch ngoài (nếu có) đã huỷ ⇒ đọc job đang chạy ở giao dịch mới.
            UUID active = requiresNew.execute(
                    s -> jobs.findActiveByTripId(UUID.fromString(tripId)).map(PlanJobEntity::getId).orElse(null));
            if (active == null) {
                throw e;
            }
            throw new ApiException(ErrorCode.PLANNER_JOB_ALREADY_RUNNING, Map.of("activeJobId", active));
        }
        Trip trip = created.trip();
        List<RetainedActivity> retained = created.retained();
        log.info("plan job created jobId={} tripId={} kind={} retained={}", jobId, trip.id(),
                created.job().kind().value(), retained.size());
        // Runner lập kế hoạch từ đúng bản chuyến đi và hoạt động giữ lại đã đọc trong khoá.
        submitAfterCommit(() -> runner.submit(jobId, account, trip, retained));
        return created.job();
    }

    /**
     * Đang trong giao dịch ngoài (chốt Idempotency-Key cùng giao dịch — BUG-003) ⇒ giao job sau khi commit, để runner
     * thấy dòng {@code plan_job} và không chạy job của giao dịch đã rollback; không có giao dịch ⇒ giao ngay.
     */
    private static void submitAfterCommit(Runnable submit) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submit.run();
                }
            });
        } else {
            submit.run();
        }
    }

    /** Job không có, id hỏng, hoặc thuộc chuyến đi của người khác ⇒ {@code PLANNER_JOB_NOT_FOUND} (R-03). */
    public PlanJob get(AccountRef account, String jobId) {
        UUID id;
        try {
            id = UUID.fromString(jobId);
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.PLANNER_JOB_NOT_FOUND);
        }
        PlanJob job = tx.execute(s -> jobs.findById(id).map(PlanJobEntity::toDomain).orElse(null));
        if (job == null) {
            throw new ApiException(ErrorCode.PLANNER_JOB_NOT_FOUND);
        }
        try {
            trips.get(account, job.tripId().toString());
        } catch (ApiException e) {
            throw new ApiException(ErrorCode.PLANNER_JOB_NOT_FOUND);
        }
        return job;
    }
}
