package com.aitravelplanner.planner.domain;

import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PlanSchedulerTest {
    private final UUID destination = UUID.randomUUID();
    private SchedulablePlace place(Integer minutes, boolean known, List<SchedulablePlace.OpeningPeriod> periods) {
        return new SchedulablePlace(UUID.randomUUID(), "attraction", minutes, known, periods, Set.of());
    }
    private DaySelection day(LocalDate date, List<SchedulablePlace> places) {
        return new DaySelection(date, destination, places, false, null, null, Map.of());
    }
    @Test void todayTenOhSevenRoundsToTenThirty() {
        LocalDate today = LocalDate.of(2026, 11, 16);
        var p = place(60, false, List.of());
        var result = new PlanScheduler().schedule(List.of(day(today, List.of(p))), today, LocalTime.of(10, 7), 0);
        assertEquals(LocalTime.of(10, 30), result.days().get(0).activities().get(0).startTime());
    }
    @Test void afterTwentyNoFirstDaySlot() {
        LocalDate today = LocalDate.of(2026, 11, 16);
        var p = place(60, false, List.of());
        var result = new PlanScheduler().schedule(List.of(day(today, List.of(p))), today, LocalTime.of(20, 15), 0);
        assertTrue(result.days().get(0).activities().isEmpty());
        assertEquals("no_time_slot", result.unscheduledSuggestions().get(0).reason());
    }
    @Test void unknownVisitDurationIsNotGuessed() {
        LocalDate today = LocalDate.of(2026, 11, 16);
        var result = new PlanScheduler().schedule(List.of(day(today, List.of(place(null, false, List.of())))),
                today, LocalTime.of(8, 0), 0);
        assertEquals("visit_duration_unknown", result.unscheduledSuggestions().get(0).reason());
    }
    @Test void obeysOpeningPeriodAndClosedDate() {
        LocalDate monday = LocalDate.of(2026, 11, 16);
        var opens = List.of(new SchedulablePlace.OpeningPeriod(DayOfWeek.MONDAY,
                LocalTime.of(8, 0), LocalTime.of(17, 0)));
        var p = place(60, true, opens);
        var closed = new SchedulablePlace(UUID.randomUUID(), "attraction", 60, true, opens, Set.of(monday));
        var result = new PlanScheduler().schedule(List.of(day(monday, List.of(p, closed))),
                monday, LocalTime.of(16, 30), 0);
        assertTrue(result.days().get(0).activities().isEmpty());
        assertEquals(2, result.unscheduledSuggestions().size());
    }
    @Test void twoDestinationsOnThreeDaysStayAllocated() {
        LocalDate start = LocalDate.of(2026, 11, 17);
        UUID second = UUID.randomUUID();
        var selections = List.of(day(start, List.of(place(60, false, List.of()))),
                day(start.plusDays(1), List.of(place(60, false, List.of()))),
                new DaySelection(start.plusDays(2), second, List.of(place(60, false, List.of())), false, null, null, Map.of()));
        var result = new PlanScheduler().schedule(selections, start.minusDays(1), LocalTime.NOON, 0);
        assertEquals(3, result.days().size());
        assertEquals(Set.of(destination, second), Set.of(result.days().get(0).destinationId(), result.days().get(2).destinationId()));
    }
    @Test void unknownTravelUsesConfiguredBufferBetweenScheduledActivities() {
        LocalDate tomorrow = LocalDate.of(2026, 11, 17);
        var a = place(60, false, List.of());
        var b = place(60, false, List.of());
        var result = new PlanScheduler().schedule(List.of(day(tomorrow, List.of(a, b))),
                tomorrow.minusDays(1), LocalTime.NOON, 30);
        assertEquals(LocalTime.of(8, 0), result.days().get(0).activities().get(0).startTime());
        assertEquals(LocalTime.of(9, 30), result.days().get(0).activities().get(1).startTime());
    }
    @Test void unknownDurationRemainsUnscheduledWhenOtherPlacesCanBeScheduled() {
        LocalDate tomorrow = LocalDate.of(2026, 11, 17);
        var missing = place(null, false, List.of());
        var known = place(60, false, List.of());
        var result = new PlanScheduler().schedule(List.of(day(tomorrow, List.of(missing, known))),
                tomorrow.minusDays(1), LocalTime.NOON, 30);
        assertEquals(1, result.days().get(0).activities().size());
        assertEquals(LocalTime.of(8, 0), result.days().get(0).activities().get(0).startTime());
        assertEquals("visit_duration_unknown", result.unscheduledSuggestions().get(0).reason());
    }
    @Test void twoOpeningSessionsSkipLunchBreak() {
        LocalDate monday = LocalDate.of(2026, 11, 16);
        var sessions = List.of(
                new SchedulablePlace.OpeningPeriod(DayOfWeek.MONDAY, LocalTime.of(8, 0), LocalTime.of(12, 0)),
                new SchedulablePlace.OpeningPeriod(DayOfWeek.MONDAY, LocalTime.of(13, 0), LocalTime.of(17, 0)));
        var p = place(90, true, sessions);
        var selection = new DaySelection(monday, destination, List.of(p), false,
                LocalTime.of(11, 0), null, Map.of());
        var result = new PlanScheduler().schedule(List.of(selection), monday.minusDays(1), LocalTime.NOON, 30);
        assertEquals(LocalTime.of(13, 0), result.days().get(0).activities().get(0).startTime());
    }
}
