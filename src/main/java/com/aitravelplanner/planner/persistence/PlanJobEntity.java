package com.aitravelplanner.planner.persistence;

import com.aitravelplanner.planner.domain.PlanJob;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/** Bảng {@code plan_job} (V6). Mọi cập nhật trạng thái đi qua câu lệnh có điều kiện ở {@link PlanJobRepository}. */
@Entity
@Table(name = "plan_job")
public class PlanJobEntity implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "trip_id", nullable = false)
    private UUID tripId;

    @Column(nullable = false)
    private String kind;

    @Column(nullable = false)
    private String status;

    private String stage;

    @Column(name = "option_count")
    private Short optionCount;

    @Column(name = "failure_code")
    private String failureCode;

    @Column(name = "cancel_reason")
    private String cancelReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Transient
    private boolean isNew;

    protected PlanJobEntity() {
    }

    /** @param kind {@code regenerate} khi chuyến đi đã có lịch trình lúc tạo job (TASK-023 FR-T023-1) */
    public static PlanJobEntity queued(UUID id, UUID tripId, PlanJob.Kind kind, Instant now) {
        PlanJobEntity e = new PlanJobEntity();
        e.id = id;
        e.tripId = tripId;
        e.kind = java.util.Objects.requireNonNull(kind, "kind").value();
        e.status = PlanJob.Status.QUEUED.value();
        e.createdAt = now;
        e.isNew = true;
        return e;
    }

    public PlanJob toDomain() {
        return new PlanJob(id, tripId, PlanJob.Kind.of(kind), PlanJob.Status.of(status), PlanJob.stageOf(stage),
                optionCount == null ? null : optionCount.intValue(), failureCode, PlanJob.CancelReason.of(cancelReason),
                createdAt, startedAt, finishedAt);
    }

    public UUID getTripId() {
        return tripId;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }
}
