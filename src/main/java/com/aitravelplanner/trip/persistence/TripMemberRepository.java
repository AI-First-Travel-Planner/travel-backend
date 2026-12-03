package com.aitravelplanner.trip.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TripMemberRepository extends JpaRepository<TripMemberEntity, UUID> {

    /**
     * Find all members in a trip
     */
    List<TripMemberEntity> findByTripId(UUID tripId);

    /**
     * Find all trips a user is a member of
     */
    List<TripMemberEntity> findByAccountId(UUID accountId);

    /**
     * Find a specific trip member
     */
    Optional<TripMemberEntity> findByTripIdAndAccountId(UUID tripId, UUID accountId);

    /**
     * Delete all members from a trip
     */
    void deleteByTripId(UUID tripId);
}