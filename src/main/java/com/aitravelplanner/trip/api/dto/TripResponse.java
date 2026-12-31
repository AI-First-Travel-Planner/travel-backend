package com.aitravelplanner.trip.api.dto;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.trip.domain.MemberRole;
import com.aitravelplanner.trip.domain.Trip;
import com.aitravelplanner.trip.persistence.TripMemberStore.Membership;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * {@code Trip} của {@code trip-api.md} §3.4 — luôn trả đủ field, kể cả khi {@code null}.
 * {@code hasItinerary} từ module itinerary (TASK-016), {@code planning} từ planner (TASK-012).
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record TripResponse(UUID id, int version, List<Stop> destinations, LocalDate startDate, LocalDate endDate,
                           int calendarDays, String timezone, long budgetVnd, String departureTime,
                           String returnTime, Integer travelerCount, List<Interest> interests,
                           TransportMode preferredTransport, TransportMode intercityTransport, boolean hasItinerary, boolean itineraryMismatch,
                           List<String> itineraryMismatchReasons, PlanningSummary planning, MemberRole myRole,
                           int memberCount, Long spendingBudgetVnd, Instant createdAt, Instant updatedAt) {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    public record Stop(UUID destinationId, String name, int order) {
    }

    /** {@code PlanningSummary} §3.4 — lấy từ lượt tạo phương án thật (TASK-012). */
    public record PlanningSummary(UUID jobId, String jobStatus, boolean optionsPending) {

        public static PlanningSummary of(com.aitravelplanner.trip.domain.PlanningSummary p) {
            return p == null ? null : new PlanningSummary(p.jobId(), p.jobStatus(), p.optionsPending());
        }
    }

    public static TripResponse from(Trip t) {
        return from(t, new Membership(MemberRole.OWNER, 1));
    }

    public static TripResponse from(Trip t, Membership membership) {
        return from(t, null, false, membership);
    }

    public static TripResponse from(Trip t, com.aitravelplanner.trip.domain.PlanningSummary planning,
                                    boolean hasItinerary, Membership membership) {
        return new TripResponse(t.id(), t.version(),
                t.destinations().stream().map(s -> new Stop(s.destinationId(), s.name(), s.order())).toList(),
                t.startDate(), t.endDate(), t.calendarDays(), t.timezone(), t.budgetVnd(),
                time(t.departureTime()), time(t.returnTime()), t.travelerCount(), t.interests(),
                t.preferredTransport(), t.intercityTransport(), hasItinerary, t.itineraryMismatch(), t.itineraryMismatchReasons(),
                PlanningSummary.of(planning), membership.role(), membership.memberCount(), t.spendingBudgetVnd(),
                t.createdAt(), t.updatedAt());
    }

    private static String time(LocalTime t) {
        return t == null ? null : t.format(HH_MM);
    }

    @Override
    public String toString() {
        return "TripResponse[id=" + id + "]";
    }
}
