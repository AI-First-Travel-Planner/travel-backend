package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import com.aitravelplanner.place.application.PlaceUsagePort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Địa điểm lịch trình đã lưu tham chiếu: hoạt động ({@code itinerary_activity.place_id}, TASK-020), gợi ý chưa xếp,
 * lựa chọn lưu trú, ăn uống (TASK-029 FR-T029-4), nơi dự phòng (TASK-191).
 */
@Component
public class ItineraryPlaceUsage implements PlaceUsagePort {

    private final ItineraryActivityRepository activities;
    private final ItineraryRepository itineraries;

    public ItineraryPlaceUsage(ItineraryActivityRepository activities, ItineraryRepository itineraries) {
        this.activities = activities;
        this.itineraries = itineraries;
    }

    @Override
    public Set<UUID> inUse(Collection<UUID> placeIds) {
        if (placeIds.isEmpty()) {
            return Set.of();
        }
        Set<UUID> out = new HashSet<>(activities.findPlaceIdsIn(placeIds));
        out.addAll(activities.findBackupPlaceIdsIn(placeIds));
        String[] ids = placeIds.stream().map(UUID::toString).toArray(String[]::new);
        itineraries.findJsonPlaceIdsIn(ids).forEach(s -> out.add(UUID.fromString(s)));
        return out;
    }

    /** Id chuyến có hoạt động ở {@code placeId} trong lịch hiện tại (TASK-065 FR-T065-4). */
    @Transactional(readOnly = true)
    public Set<UUID> tripIdsWithPlace(UUID placeId) {
        return new HashSet<>(activities.findTripIdsByPlaceId(placeId));
    }
}
