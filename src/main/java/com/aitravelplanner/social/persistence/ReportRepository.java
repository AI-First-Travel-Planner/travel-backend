package com.aitravelplanner.social.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface ReportRepository extends JpaRepository<ReportEntity, UUID> {

    /**
     * Find reports by status with pagination, ordered by creation date descending
     */
    Page<ReportEntity> findByStatusOrderByCreatedAtDesc(String status, Pageable pageable);

    /**
     * Find reports about an account with pagination, ordered by creation date descending
     */
    Page<ReportEntity> findByReportedAccountIdOrderByCreatedAtDesc(UUID reportedAccountId, Pageable pageable);
}