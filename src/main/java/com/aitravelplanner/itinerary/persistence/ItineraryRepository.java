package com.aitravelplanner.itinerary.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** {@code itinerary}. */
public interface ItineraryRepository extends JpaRepository<ItineraryEntity, UUID> {

    Optional<ItineraryEntity> findByTripId(UUID tripId);

    boolean existsByTripId(UUID tripId);

    /** Chuyến đi nào trong lô đã có lịch trình — một truy vấn cho cả trang (không N+1). */
    @Query("select i.tripId from ItineraryEntity i where i.tripId in :tripIds")
    List<UUID> findTripIdsWithItinerary(@Param("tripIds") Collection<UUID> tripIds);
}
