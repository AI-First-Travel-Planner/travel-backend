package com.aitravelplanner.itinerary.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** {@code itinerary_custom_place}. Luôn đọc theo {@code trip_id}: nơi của chuyến khác coi như không có. */
public interface ItineraryCustomPlaceRepository extends JpaRepository<ItineraryCustomPlaceEntity, UUID> {

    List<ItineraryCustomPlaceEntity> findByTripIdIn(Collection<UUID> tripIds);

    List<ItineraryCustomPlaceEntity> findByTripIdAndIdIn(UUID tripId, Collection<UUID> ids);
}
