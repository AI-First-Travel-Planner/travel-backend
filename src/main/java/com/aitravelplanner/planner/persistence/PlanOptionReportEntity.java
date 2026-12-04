package com.aitravelplanner.planner.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Bảng {@code plan_option_report} (V11, TASK-019): báo phương án không phù hợp. Chỉ đọc qua JPA; ghi bằng
 * {@link PlanOptionReportRepository#insertIfAbsent} để lần ghi trùng không làm hỏng giao dịch.
 */
@Entity
@Table(name = "plan_option_report")
public class PlanOptionReportEntity {

    @Id
    private UUID id;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Column(name = "trip_id", nullable = false)
    private UUID tripId;

    @Column(name = "job_id", nullable = false)
    private UUID jobId;

    @Column(name = "option_id", nullable = false)
    private UUID optionId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "option_snapshot", nullable = false, columnDefinition = "jsonb")
    private String optionSnapshot;

    @Column(length = 1000)
    private String reason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected PlanOptionReportEntity() {
    }

    public UUID getId() {
        return id;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public UUID getTripId() {
        return tripId;
    }

    public UUID getJobId() {
        return jobId;
    }

    public UUID getOptionId() {
        return optionId;
    }

    public String getOptionSnapshot() {
        return optionSnapshot;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
