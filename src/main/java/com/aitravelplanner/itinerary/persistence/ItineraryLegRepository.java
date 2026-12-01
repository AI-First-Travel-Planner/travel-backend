package com.aitravelplanner.itinerary.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** {@code itinerary_leg}. */
public interface ItineraryLegRepository extends JpaRepository<ItineraryLegEntity, UUID> {

    List<ItineraryLegEntity> findByDayIdIn(Collection<UUID> dayIds);
}
