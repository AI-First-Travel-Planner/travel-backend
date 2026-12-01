package com.aitravelplanner.planner.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/** Bảng {@code plan_option} (V6): phương án chờ chọn, bản chụp {@code PlanOption} dạng {@code jsonb} (Q-DB-03). */
@Entity
@Table(name = "plan_option")
public class PlanOptionEntity implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "job_id", nullable = false)
    private UUID jobId;

    @Column(nullable = false)
    private short rank;

    @Column(nullable = false)
    private String kind;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String snapshot;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Transient
    private boolean isNew;

    protected PlanOptionEntity() {
    }

    public static PlanOptionEntity of(UUID id, UUID jobId, int rank, String kind, String snapshot, Instant now) {
        PlanOptionEntity e = new PlanOptionEntity();
        e.id = id;
        e.jobId = jobId;
        e.rank = (short) rank;
        e.kind = kind;
        e.snapshot = snapshot;
        e.createdAt = now;
        e.isNew = true;
        return e;
    }

    public UUID getJobId() {
        return jobId;
    }

    public int getRank() {
        return rank;
    }

    public String getKind() {
        return kind;
    }

    public String getSnapshot() {
        return snapshot;
    }

    public Instant getCreatedAt() {
        return createdAt;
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
