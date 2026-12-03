package com.aitravelplanner.analytics.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface ActivityLogRepository extends JpaRepository<ActivityLogEntity, UUID> {

    /**
     * Find activity logs for an account with pagination, ordered by creation date descending
     */
    Page<ActivityLogEntity> findByAccountIdOrderByCreatedAtDesc(UUID accountId, Pageable pageable);

    /**
     * Find activity logs by account and action
     */
    List<ActivityLogEntity> findByAccountIdAndAction(UUID accountId, String action);
}