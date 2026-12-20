package com.aitravelplanner.planner.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

/** {@code plan_option}. */
public interface PlanOptionRepository extends JpaRepository<PlanOptionEntity, UUID> {

    /** Phương án của một job theo {@code rank} tăng dần (TASK-012). */
    java.util.List<PlanOptionEntity> findByJobIdOrderByRankAsc(UUID jobId);

    /** Job trong {@code jobIds} còn phương án chờ chọn (TASK-068). */
    @org.springframework.data.jpa.repository.Query(
            "SELECT DISTINCT o.jobId FROM PlanOptionEntity o WHERE o.jobId IN :jobIds")
    java.util.Set<UUID> jobsWithOptions(
            @org.springframework.data.repository.query.Param("jobIds") java.util.Collection<UUID> jobIds);

    /** Bỏ phương án chờ chọn của mọi job trước của chuyến đi (AC-BE-21.7 / AC-F16.5). */
    @Modifying
    @Query("delete from PlanOptionEntity o where o.jobId in "
            + "(select j.id from PlanJobEntity j where j.tripId = :tripId)")
    int deleteByTripId(@Param("tripId") UUID tripId);

    /**
     * Trong {@code placeIds}, các địa điểm có trong bản chụp phương án chờ chọn — hoạt động các ngày, gợi ý chưa
     * xếp được, lựa chọn lưu trú và ăn uống ({@code PlanOptionSnapshotFactory}), TASK-020, TASK-029 FR-T029-4.
     */
    @Query(value = "select distinct p.id from plan_option o, lateral ("
            + "select jsonb_path_query(o.snapshot, '$.days[*].activities[*].place.id') #>> '{}' as id "
            + "union all select jsonb_path_query(o.snapshot, '$.unscheduledSuggestions[*].place.id') #>> '{}' "
            + "union all select jsonb_path_query(o.snapshot, '$.lodgingOptions[*].choices[*].place.id') #>> '{}' "
            + "union all select jsonb_path_query(o.snapshot, '$.days[*].diningOptions[*].place.id') #>> '{}') p "
            + "where p.id = any(cast(:placeIds as text[]))", nativeQuery = true)
    java.util.List<String> findSnapshotPlaceIdsIn(@Param("placeIds") String[] placeIds);
}
