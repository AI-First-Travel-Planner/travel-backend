package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.itinerary.persistence.ItineraryActivityEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryDayEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryDayRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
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
 * hoặc đã sửa tay của lịch trình đã lưu, ngày lấy theo ngày lịch của {@code itinerary_day}.
 */
@Component
public class PlannerItineraryAdapter implements PlannerItineraryPort {

    private final ItineraryRepository itineraries;
    private final ItineraryDayRepository days;
    private final ItineraryActivityRepository activities;

    public PlannerItineraryAdapter(ItineraryRepository itineraries, ItineraryDayRepository days,
                                   ItineraryActivityRepository activities) {
        this.itineraries = itineraries;
        this.days = days;
        this.activities = activities;
    }

    @Override
    public Optional<List<RetainedActivity>> retainedFor(UUID tripId) {
        return itineraries.findByTripId(tripId).map(itinerary -> {
            Map<UUID, LocalDate> dateOfDay = days.findByItineraryIdOrderByDayIndexAsc(itinerary.getId()).stream()
                    .collect(Collectors.toMap(ItineraryDayEntity::getId, ItineraryDayEntity::getDayDate));
            if (dateOfDay.isEmpty()) {
                return List.of();
            }
            List<RetainedActivity> out = new ArrayList<>();
            for (ItineraryActivityEntity a : activities.findByDayIdInOrderByStartTimeAscEndTimeAsc(dateOfDay.keySet())) {
                if (a.isPinned() || a.isManuallyEdited()) {
                    out.add(new RetainedActivity(dateOfDay.get(a.getDayId()), a.getPlaceId(), a.getStartTime(),
                            a.getEndTime(), a.isPinned(), a.isManuallyEdited()));
                }
            }
            out.sort(Comparator.comparing(RetainedActivity::date).thenComparing(RetainedActivity::startTime));
            return List.copyOf(out);
        });
    }
}
