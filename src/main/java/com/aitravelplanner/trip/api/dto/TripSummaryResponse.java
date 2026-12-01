package com.aitravelplanner.trip.api.dto;

import com.aitravelplanner.trip.domain.Trip;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * {@code TripSummary} của {@code trip-api.md} §3.5 — đúng 10 field, luôn trả cả field {@code null}.
 * {@code hasItinerary = false} và {@code planning = null} cố định tới khi có module itinerary/planner (TASK-006 §5.1).
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record TripSummaryResponse(UUID id, List<TripResponse.Stop> destinations, LocalDate startDate,
                                  LocalDate endDate, int calendarDays, long budgetVnd, boolean hasItinerary,
                                  boolean itineraryMismatch, TripResponse.PlanningSummary planning,
                                  Instant updatedAt) {

    public static TripSummaryResponse from(Trip t) {
        return from(t, null);
    }

    public static TripSummaryResponse from(Trip t, com.aitravelplanner.trip.domain.PlanningSummary planning) {
        return new TripSummaryResponse(t.id(),
                t.destinations().stream().map(s -> new TripResponse.Stop(s.destinationId(), s.name(), s.order()))
                        .toList(),
                t.startDate(), t.endDate(), t.calendarDays(), t.budgetVnd(), false, t.itineraryMismatch(),
                TripResponse.PlanningSummary.of(planning),
                t.updatedAt());
    }

    @Override
    public String toString() {
        return "TripSummaryResponse[id=" + id + "]";
    }
}
