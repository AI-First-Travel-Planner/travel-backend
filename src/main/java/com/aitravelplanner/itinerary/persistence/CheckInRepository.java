package com.aitravelplanner.itinerary.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface CheckInRepository extends JpaRepository<CheckInEntity, UUID> {

    /**
     * Find check-ins for an activity with pagination, ordered by check-in time descending
     */
    Page<CheckInEntity> findByActivityIdOrderByCheckedInAtDesc(UUID activityId, Pageable pageable);

    /**
     * Find check-in by activity and account (one per person per activity)
     */
    Optional<CheckInEntity> findByActivityIdAndAccountId(UUID activityId, UUID accountId);
}