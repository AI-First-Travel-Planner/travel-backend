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

    /** Bỏ phương án chờ chọn của mọi job trước của chuyến đi (AC-BE-21.7 / AC-F16.5). */
    @Modifying
    @Query("delete from PlanOptionEntity o where o.jobId in "
            + "(select j.id from PlanJobEntity j where j.tripId = :tripId)")
    int deleteByTripId(@Param("tripId") UUID tripId);
}
