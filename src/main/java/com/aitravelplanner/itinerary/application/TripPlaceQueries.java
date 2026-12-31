package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryCustomPlaceEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryCustomPlaceRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Nơi có trong lịch của một chuyến, cho nhóm chat của chuyến (TASK-214 FR-T214-4). Người gọi đã kiểm quyền vào chuyến. */
@Component
@Transactional(readOnly = true)
public class TripPlaceQueries {

    private final ItineraryActivityRepository activities;
    private final ItineraryCustomPlaceRepository customPlaces;

    public TripPlaceQueries(ItineraryActivityRepository activities, ItineraryCustomPlaceRepository customPlaces) {
        this.activities = activities;
        this.customPlaces = customPlaces;
    }

    /** Tên, địa chỉ là dữ liệu riêng của chuyến: không log. */
    public record CustomPlace(UUID id, UUID destinationId, String kind, String name, String address) {

        @Override
        public String toString() {
            return "CustomPlace[id=" + id + "]";
        }
    }

    public boolean isInItinerary(UUID tripId, UUID placeId) {
        return activities.findTripIdsByPlaceId(placeId).contains(tripId);
    }

    /** Hoạt động đang có trong lịch của chuyến, cho khoản chi gắn hoạt động (TASK-219). */
    public Set<UUID> activityIds(UUID tripId) {
        return Set.copyOf(activities.findIdsByTripId(tripId));
    }

    /** Nơi tự thêm của đúng chuyến này. */
    public Optional<CustomPlace> customPlace(UUID tripId, UUID id) {
        return customPlaces.findByTripIdAndIdIn(tripId, List.of(id)).stream().findFirst().map(TripPlaceQueries::of);
    }

    /** Theo id, không kiểm chuyến: chỉ cho tin đã gửi vào nhóm của chính chuyến đó. */
    public Map<UUID, CustomPlace> customPlaces(Collection<UUID> ids) {
        return ids.isEmpty() ? Map.of() : customPlaces.findAllById(ids).stream().map(TripPlaceQueries::of)
                .collect(Collectors.toMap(CustomPlace::id, p -> p));
    }

    private static CustomPlace of(ItineraryCustomPlaceEntity e) {
        return new CustomPlace(e.getId(), e.getDestinationId(), e.getKind(), e.getName(), e.getAddress());
    }
}
