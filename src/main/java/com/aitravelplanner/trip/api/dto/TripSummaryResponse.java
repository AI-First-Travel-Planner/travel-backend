package com.aitravelplanner.trip.api.dto;

import com.aitravelplanner.trip.domain.MemberRole;
import com.aitravelplanner.trip.domain.Trip;
import com.aitravelplanner.trip.persistence.TripMemberStore.Membership;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * {@code TripSummary} của {@code trip-api.md} §3.5 — luôn trả cả field {@code null}.
 * {@code hasItinerary} từ module itinerary (TASK-016), {@code planning} từ planner (TASK-012).
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record TripSummaryResponse(UUID id, List<TripResponse.Stop> destinations, LocalDate startDate,
                                  LocalDate endDate, int calendarDays, long budgetVnd, boolean hasItinerary,
                                  boolean itineraryMismatch, TripResponse.PlanningSummary planning,
                                  MemberRole myRole, int memberCount, Instant updatedAt) {

    public static TripSummaryResponse from(Trip t) {
        return from(t, null, false, new Membership(MemberRole.OWNER, 1));
    }

    public static TripSummaryResponse from(Trip t, com.aitravelplanner.trip.domain.PlanningSummary planning,
                                           boolean hasItinerary, Membership membership) {
        return new TripSummaryResponse(t.id(),
                t.destinations().stream().map(s -> new TripResponse.Stop(s.destinationId(), s.name(), s.order()))
                        .toList(),
                t.startDate(), t.endDate(), t.calendarDays(), t.budgetVnd(), hasItinerary, t.itineraryMismatch(),
                TripResponse.PlanningSummary.of(planning), membership.role(), membership.memberCount(),
                t.updatedAt());
    }

    @Override
    public String toString() {
        return "TripSummaryResponse[id=" + id + "]";
    }
}
