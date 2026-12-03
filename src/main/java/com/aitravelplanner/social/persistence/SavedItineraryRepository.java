package com.aitravelplanner.social.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface SavedItineraryRepository extends JpaRepository<SavedItineraryEntity, UUID> {

    /**
     * Find saved itineraries for an account with pagination, ordered by saved date descending
     */
    Page<SavedItineraryEntity> findByAccountIdOrderBySavedAtDesc(UUID accountId, Pageable pageable);

    /**
     * Check if an account has saved an itinerary
     */
    boolean existsByAccountIdAndItineraryId(UUID accountId, UUID itineraryId);
}