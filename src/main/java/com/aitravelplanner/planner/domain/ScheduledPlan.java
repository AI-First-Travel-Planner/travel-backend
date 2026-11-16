package com.aitravelplanner.planner.domain;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** Output thuần Java; TASK-012 mới map sang API DTO. */
public record ScheduledPlan(List<Day> days, List<UnscheduledSuggestion> unscheduledSuggestions) {
    public ScheduledPlan {
        days = List.copyOf(days);
        unscheduledSuggestions = List.copyOf(unscheduledSuggestions);
    }

    public record Day(LocalDate date, UUID destinationId, boolean intercityTravelDay,
                      List<Activity> activities) {
        public Day { activities = List.copyOf(activities); }
    }

    public record Activity(UUID id, SchedulablePlace place,
                           LocalTime startTime, LocalTime endTime) { }

    public record UnscheduledSuggestion(UUID placeId, LocalDate date, String reason) { }
}
