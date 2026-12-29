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

    boolean existsByIdAndStatus(UUID id, String status);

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

    /**
     * Lượt tạo chưa kết thúc vòng đời của các chuyến đi (TASK-012): {@code queued}/{@code running}, hoặc
     * {@code succeeded} còn phương án chờ chọn — mới nhất trước.
     */
    @Query("select j from PlanJobEntity j where j.tripId in :tripIds and (j.status in ('queued', 'running') "
            + "or (j.status = 'succeeded' and exists (select 1 from PlanOptionEntity o where o.jobId = j.id))) "
            + "order by j.createdAt desc")
    java.util.List<PlanJobEntity> findOpenByTripIds(@Param("tripIds") java.util.Collection<UUID> tripIds);

    /** Lượt tạo thành công của các chuyến đi, xong trước {@code before}, mới xong nhất trước (TASK-163 §6.1). */
    @Query("select j from PlanJobEntity j where j.tripId in :tripIds and j.status = 'succeeded' "
            + "and j.finishedAt < :before order by j.finishedAt desc")
    java.util.List<PlanJobEntity> findSucceededBefore(@Param("tripIds") java.util.Collection<UUID> tripIds,
                                                      @Param("before") Instant before);

    /** Sửa chuyến đi (TASK-012, AC-BE-18.5): job đang chạy ⇒ {@code cancelled} {@code trip_changed}. */
    @Modifying
    @Query("update PlanJobEntity j set j.status = 'cancelled', j.stage = null, j.cancelReason = 'trip_changed', "
            + "j.finishedAt = :now where j.tripId = :tripId and j.status in ('queued', 'running')")
    int cancelActive(@Param("tripId") UUID tripId, @Param("now") Instant now);

    /** Khởi động lại tiến trình (ADR-E02 §3): mọi job đang chạy thành {@code failed}. */
    @Modifying
    @Query("update PlanJobEntity j set j.status = 'failed', j.stage = null, j.failureCode = :code, "
            + "j.finishedAt = :now where j.status in ('queued', 'running')")
    int failAllActive(@Param("code") String code, @Param("now") Instant now);

    /** Job còn {@code queued}/{@code running} tạo trước {@code before} ⇒ {@code failed} (quét định kỳ, BUG-004). */
    @Modifying
    @Query("update PlanJobEntity j set j.status = 'failed', j.stage = null, j.failureCode = :code, "
            + "j.finishedAt = :now where j.status in ('queued', 'running') and j.createdAt < :before")
    int failStale(@Param("code") String code, @Param("before") Instant before, @Param("now") Instant now);
}
