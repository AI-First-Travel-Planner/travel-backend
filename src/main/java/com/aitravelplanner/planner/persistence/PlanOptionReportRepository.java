package com.aitravelplanner.planner.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** {@code plan_option_report} (TASK-019). */
public interface PlanOptionReportRepository extends JpaRepository<PlanOptionReportEntity, UUID> {

    Optional<PlanOptionReportEntity> findByAccountIdAndOptionId(UUID accountId, UUID optionId);

    /**
     * Ghi báo cáo nếu tài khoản chưa báo phương án này. Trùng {@code (account_id, option_id)} ⇒ không ghi, không ném
     * lỗi: lỗi unique ở Postgres làm hỏng cả giao dịch đang giữ {@code Idempotency-Key}. Request cùng lúc chờ dòng kia
     * commit rồi bỏ qua. Trả số dòng đã ghi (0 hoặc 1).
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO plan_option_report (id, account_id, trip_id, job_id, option_id, option_snapshot, "
            + "reason, created_at) VALUES (:id, :accountId, :tripId, :jobId, :optionId, cast(:snapshot as jsonb), "
            + ":reason, :createdAt) ON CONFLICT (account_id, option_id) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("accountId") UUID accountId, @Param("tripId") UUID tripId,
                       @Param("jobId") UUID jobId, @Param("optionId") UUID optionId,
                       @Param("snapshot") String snapshot, @Param("reason") String reason,
                       @Param("createdAt") Instant createdAt);
}
