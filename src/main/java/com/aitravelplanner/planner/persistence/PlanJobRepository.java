package com.aitravelplanner.planner.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * {@code plan_job}. Runner chỉ ghi có điều kiện theo trạng thái hiện tại (TASK-015 FR-T015-4): job đã bị xoá hoặc đã
 * kết thúc thì câu lệnh không đổi dòng nào và kết quả bị bỏ.
 */
public interface PlanJobRepository extends JpaRepository<PlanJobEntity, UUID> {

    @Query("select j from PlanJobEntity j where j.tripId = :tripId and j.status in ('queued', 'running')")
    Optional<PlanJobEntity> findActiveByTripId(@Param("tripId") UUID tripId);

    @Modifying
    @Query("update PlanJobEntity j set j.status = 'running', j.startedAt = :now where j.id = :id and j.status = 'queued'")
    int markRunning(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying
    @Query("update PlanJobEntity j set j.stage = :stage where j.id = :id and j.status = 'running'")
    int updateStage(@Param("id") UUID id, @Param("stage") String stage);

    @Modifying
    @Query("update PlanJobEntity j set j.status = 'succeeded', j.stage = null, j.optionCount = :count, "
            + "j.finishedAt = :now where j.id = :id and j.status = 'running'")
    int markSucceeded(@Param("id") UUID id, @Param("count") short count, @Param("now") Instant now);

    @Modifying
    @Query("update PlanJobEntity j set j.status = 'failed', j.stage = null, j.failureCode = :code, "
            + "j.finishedAt = :now where j.id = :id and j.status in ('queued', 'running')")
    int markFailed(@Param("id") UUID id, @Param("code") String code, @Param("now") Instant now);

    /** Khởi động lại tiến trình (ADR-E02 §3): mọi job đang chạy thành {@code failed}. */
    @Modifying
    @Query("update PlanJobEntity j set j.status = 'failed', j.stage = null, j.failureCode = :code, "
            + "j.finishedAt = :now where j.status in ('queued', 'running')")
    int failAllActive(@Param("code") String code, @Param("now") Instant now);
}
