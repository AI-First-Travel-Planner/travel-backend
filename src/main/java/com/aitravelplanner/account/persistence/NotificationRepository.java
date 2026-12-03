package com.aitravelplanner.account.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface NotificationRepository extends JpaRepository<NotificationEntity, UUID> {

    /**
     * Find notifications for an account ordered by creation date descending
     */
    Page<NotificationEntity> findByAccountIdOrderByCreatedAtDesc(UUID accountId, Pageable pageable);

    /**
     * Find notifications by account and read status
     */
    Page<NotificationEntity> findByAccountIdAndIsReadOrderByCreatedAtDesc(UUID accountId, boolean isRead, Pageable pageable);

    /**
     * Count unread notifications for an account
     */
    long countByAccountIdAndIsReadFalse(UUID accountId);
}