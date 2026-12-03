package com.aitravelplanner.trip.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface TripPreferenceRepository extends JpaRepository<TripPreferenceEntity, UUID> {

    /**
     * Find preferences for a trip
     */
    Optional<TripPreferenceEntity> findByTripId(UUID tripId);
}