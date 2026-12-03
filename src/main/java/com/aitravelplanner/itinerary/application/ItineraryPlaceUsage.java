package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.place.application.PlaceUsagePort;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Địa điểm nằm trong hoạt động của lịch trình đã lưu ({@code itinerary_activity.place_id}, TASK-020). */
@Component
public class ItineraryPlaceUsage implements PlaceUsagePort {

    private final ItineraryActivityRepository activities;

    public ItineraryPlaceUsage(ItineraryActivityRepository activities) {
        this.activities = activities;
    }

    @Override
    public Set<UUID> inUse(Collection<UUID> placeIds) {
        if (placeIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(activities.findPlaceIdsIn(placeIds));
    }
}
