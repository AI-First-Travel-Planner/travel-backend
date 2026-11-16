package com.aitravelplanner.planner.domain;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** AI đã chọn địa điểm theo ngày, đúng thứ tự; TASK-011 sẽ ánh xạ từ Place. */
public record DaySelection(
        LocalDate date,
        UUID destinationId,
        List<SchedulablePlace> places,
        boolean intercityTravelDay,
        LocalTime departureTime,
        LocalTime returnTime,
        Map<UUID, Integer> travelMinutesBefore) {

    public DaySelection {
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(destinationId, "destinationId");
        places = List.copyOf(Objects.requireNonNull(places, "places"));
        travelMinutesBefore = Map.copyOf(Objects.requireNonNull(travelMinutesBefore, "travelMinutesBefore"));
        for (Integer minutes : travelMinutesBefore.values()) {
            if (minutes == null || minutes < 0) {
                throw new IllegalArgumentException("Travel minutes must be >= 0");
            }
        }
    }
}
