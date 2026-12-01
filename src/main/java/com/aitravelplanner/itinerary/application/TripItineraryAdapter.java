package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import com.aitravelplanner.trip.application.TripItineraryPort;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** {@code itinerary} implement cổng {@link TripItineraryPort} của {@code trip} (TASK-016) — chỉ đọc bảng của mình. */
@Component
public class TripItineraryAdapter implements TripItineraryPort {

    private final ItineraryRepository itineraries;

    public TripItineraryAdapter(ItineraryRepository itineraries) {
        this.itineraries = itineraries;
    }

    @Override
    public boolean hasItinerary(UUID tripId) {
        return itineraries.existsByTripId(tripId);
    }

    @Override
    public Set<UUID> withItinerary(Collection<UUID> tripIds) {
        if (tripIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(itineraries.findTripIdsWithItinerary(tripIds));
    }
}
