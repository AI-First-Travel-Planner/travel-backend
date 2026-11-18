package com.aitravelplanner.planner.domain;

import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PlanValidatorTest {
    private final LocalDate monday = LocalDate.of(2026, 11, 16);
    private final UUID dest = UUID.randomUUID();
    private SchedulablePlace place(boolean hoursKnown) {
        var periods = hoursKnown
                ? List.of(new SchedulablePlace.OpeningPeriod(DayOfWeek.MONDAY, LocalTime.of(8, 0), LocalTime.of(17, 0)))
                : List.<SchedulablePlace.OpeningPeriod>of();
        return new SchedulablePlace(UUID.randomUUID(), "attraction", 60, hoursKnown, periods, Set.of());
    }
    private ScheduledPlan.Activity activity(SchedulablePlace place, int startHour, int endHour) {
        return new ScheduledPlan.Activity(UUID.randomUUID(), place, LocalTime.of(startHour, 0), LocalTime.of(endHour, 0));
    }
    private PlanValidator.ValidationResult validate(List<ScheduledPlan.Activity> activities) {
        return validate(activities, null, null);
    }
    private PlanValidator.ValidationResult validate(List<ScheduledPlan.Activity> activities,
                                                   LocalTime departureTime, LocalTime returnTime) {
        var day = new ScheduledPlan.Day(monday, dest, false, activities);
        return new PlanValidator().validate(new ScheduledPlan(List.of(day), List.of()),
                1, Set.of(dest), monday, false, departureTime, returnTime);
    }
    @Test void overlapMakesPlanInvalid() {
        var a = place(false);
        var result = validate(List.of(activity(a, 9, 10), activity(a, 9, 10)));
        assertFalse(result.isValid());
        assertTrue(result.violations().stream().anyMatch(v -> v.code().equals("time_overlap")));
    }
    @Test void outsideOpeningHoursMakesPlanInvalid() {
        var result = validate(List.of(activity(place(true), 17, 18)));
        assertFalse(result.isValid());
        assertTrue(result.violations().stream().anyMatch(v -> v.code().equals("outside_opening_hours")));
    }
    @Test void unknownHoursOnlyWarn() {
        var result = validate(List.of(activity(place(false), 9, 10)));
        assertTrue(result.isValid());
        assertEquals("opening_hours_unknown", result.warnings().get(0).code());
    }
    @Test void emptyNormalDayIsInvalidButLateFirstDayIsAllowed() {
        assertFalse(validate(List.of()).isValid());
        var day = new ScheduledPlan.Day(monday, dest, false, List.of());
        assertTrue(new PlanValidator().validate(new ScheduledPlan(List.of(day), List.of()),
                1, Set.of(dest), monday, true, null, null).isValid());
    }
    @Test void anyViolationCannotBeValid() {
        var result = new PlanValidator().validate(new ScheduledPlan(List.of(), List.of()),
                1, Set.of(dest), monday, false, null, null);
        assertFalse(result.isValid());
        assertFalse(result.violations().isEmpty());
    }
    @Test void equalStartEndIsInvalidUnderProposedRule() {
        var p = place(false);
        var activity = new ScheduledPlan.Activity(UUID.randomUUID(), p, LocalTime.of(10, 0), LocalTime.of(10, 0));
        assertTrue(validate(List.of(activity)).violations().stream()
                .anyMatch(v -> v.code().equals("invalid_time_range")));
    }
    @Test void dateOutsideTripIsInvalid() {
        var p = place(false);
        var day = new ScheduledPlan.Day(monday.plusDays(2), dest, false, List.of(activity(p, 9, 10)));
        var result = new PlanValidator().validate(new ScheduledPlan(List.of(day), List.of()),
                1, Set.of(dest), monday, false, null, null);
        assertTrue(result.violations().stream().anyMatch(v -> v.code().equals("invalid_day_date")));
    }
    @Test void intercityEmptyDayIsAllowedUnderInputFlagProposal() {
        var day = new ScheduledPlan.Day(monday, dest, true, List.of());
        var result = new PlanValidator().validate(new ScheduledPlan(List.of(day), List.of()),
                1, Set.of(dest), monday, false, null, null);
        assertTrue(result.isValid());
    }

    @Test void emptyFirstDayWithLessThanTwoHoursAfterDepartureIsAllowed() {
        var result = validate(List.of(), LocalTime.of(20, 0), null);
        assertTrue(result.isValid());
    }

    @Test void emptyLastDayWithLessThanTwoHoursBeforeReturnIsAllowed() {
        var result = validate(List.of(), null, LocalTime.of(9, 59));
        assertTrue(result.isValid());
    }

    @Test void emptyFirstDayWithExactlyTwoHoursAfterDepartureIsInvalid() {
        var result = validate(List.of(), LocalTime.of(19, 0), null);
        assertFalse(result.isValid());
        assertTrue(result.violations().stream().anyMatch(v -> v.code().equals("empty_day")));
    }

    @Test void emptyLastDayWithExactlyTwoHoursBeforeReturnIsInvalid() {
        var result = validate(List.of(), null, LocalTime.of(10, 0));
        assertFalse(result.isValid());
        assertTrue(result.violations().stream().anyMatch(v -> v.code().equals("empty_day")));
    }

    @Test void wrongDayCountIsReported() {
        var day = new ScheduledPlan.Day(monday, dest, false, List.of(activity(place(false), 9, 10)));
        var result = new PlanValidator().validate(new ScheduledPlan(List.of(day), List.of()),
                2, Set.of(dest), monday, false, null, null);
        assertFalse(result.isValid());
        assertTrue(result.violations().stream().anyMatch(v -> v.code().equals("invalid_day_count")));
    }

    @Test void missingRequiredDestinationIsReported() {
        UUID anotherDestination = UUID.randomUUID();
        var day = new ScheduledPlan.Day(monday, dest, false, List.of(activity(place(false), 9, 10)));
        var result = new PlanValidator().validate(new ScheduledPlan(List.of(day), List.of()),
                1, Set.of(dest, anotherDestination), monday, false, null, null);
        assertFalse(result.isValid());
        assertTrue(result.violations().stream().anyMatch(v -> v.code().equals("destination_missing_day")));
    }
}
