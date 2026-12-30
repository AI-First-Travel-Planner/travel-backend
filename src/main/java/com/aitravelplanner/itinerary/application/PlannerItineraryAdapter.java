package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.itinerary.persistence.ItineraryActivityEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryDayEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryDayRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.application.PlannerItineraryPort;
import com.aitravelplanner.planner.domain.RetainedActivity;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * {@code itinerary} triển khai cổng {@link PlannerItineraryPort} của {@code planner} (TASK-023): đọc hoạt động đã ghim
 * hoặc đã sửa tay của lịch trình đã lưu, ngày lấy theo ngày lịch của {@code itinerary_day}. Nơi tự thêm đi kèm
 * {@link Place} của nó vì không có trong dữ liệu địa điểm chung (TASK-179).
 */
@Component
public class PlannerItineraryAdapter implements PlannerItineraryPort {

    private final ItineraryRepository itineraries;
    private final ItineraryDayRepository days;
    private final ItineraryActivityRepository activities;
    private final CustomPlaces customPlaces;

    public PlannerItineraryAdapter(ItineraryRepository itineraries, ItineraryDayRepository days,
                                   ItineraryActivityRepository activities, CustomPlaces customPlaces) {
        this.itineraries = itineraries;
        this.days = days;
        this.activities = activities;
        this.customPlaces = customPlaces;
    }

    @Override
    public Optional<List<RetainedActivity>> retainedFor(UUID tripId) {
        return itineraries.findByTripId(tripId).map(itinerary -> {
            Map<UUID, ItineraryDayEntity> dayById = days.findByItineraryIdOrderByDayIndexAsc(itinerary.getId()).stream()
                    .collect(Collectors.toMap(ItineraryDayEntity::getId, d -> d));
            if (dayById.isEmpty()) {
                return List.of();
            }
            Map<UUID, Place> custom = customPlaces.ofTrip(tripId);
            List<RetainedActivity> out = new ArrayList<>();
            for (ItineraryActivityEntity a : activities.findByDayIdInOrderByStartTimeAscEndTimeAsc(dayById.keySet())) {
                if (a.isPinned() || a.isManuallyEdited()) {
                    ItineraryDayEntity day = dayById.get(a.getDayId());
                    Place place = custom.get(a.getPlaceId());
                    out.add(new RetainedActivity(day.getDayDate(), a.getPlaceId(), a.getStartTime(), a.getEndTime(),
                            a.isPinned(), a.isManuallyEdited(),
                            place == null ? null : place.inDestination(day.getDestinationId())));
                }
            }
            out.sort(Comparator.comparing(RetainedActivity::date).thenComparing(RetainedActivity::startTime));
            return List.copyOf(out);
        });
    }
}
