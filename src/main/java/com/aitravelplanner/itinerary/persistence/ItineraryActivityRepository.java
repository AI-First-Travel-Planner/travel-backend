package com.aitravelplanner.itinerary.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** {@code itinerary_activity}. */
public interface ItineraryActivityRepository extends JpaRepository<ItineraryActivityEntity, UUID> {

    List<ItineraryActivityEntity> findByDayIdInOrderByStartTimeAscEndTimeAsc(Collection<UUID> dayIds);
}
