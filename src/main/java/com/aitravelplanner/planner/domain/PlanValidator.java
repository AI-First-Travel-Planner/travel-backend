package com.aitravelplanner.planner.domain;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Kiểm tra phương án tất định, không tạo dữ liệu giả để hợp thức hóa lịch. */
public final class PlanValidator {
    private static final LocalTime DAY_START = LocalTime.of(8, 0);
    private static final LocalTime DAY_END = LocalTime.of(21, 0);

    public ValidationResult validate(ScheduledPlan plan, int expectedDayCount,
                                     Set<UUID> requiredDestinations,
                                     LocalDate firstDay, boolean firstDayAfter20WithoutDeparture,
                                     LocalTime departureTime, LocalTime returnTime) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(requiredDestinations, "requiredDestinations");
        Objects.requireNonNull(firstDay, "firstDay");
        List<Issue> violations = new ArrayList<>();
        List<Issue> warnings = new ArrayList<>();

        if (plan.days().size() != expectedDayCount) {
            violations.add(new Issue("invalid_day_count", null, null));
        }
        if (expectedDayCount <= 0) throw new IllegalArgumentException("expectedDayCount must be positive");
        Set<LocalDate> seenDates = new HashSet<>();
        Set<UUID> destinations = new HashSet<>();

        for (ScheduledPlan.Day day : plan.days()) {
            destinations.add(day.destinationId());
            if (day.date().isBefore(firstDay) || !day.date().isBefore(firstDay.plusDays(expectedDayCount))) {
                violations.add(new Issue("invalid_day_date", day.date(), null));
            }
            if (!seenDates.add(day.date())) {
                violations.add(new Issue("duplicate_day", day.date(), null));
            }
            boolean shortBoundaryWindow = hasLessThanTwoHoursAtTripBoundary(day.date(), firstDay,
                    expectedDayCount, departureTime, returnTime);
            if (day.activities().isEmpty() && !day.intercityTravelDay()
                    && !(firstDayAfter20WithoutDeparture && day.date().equals(firstDay))
                    && !shortBoundaryWindow) {
                violations.add(new Issue("empty_day", day.date(), null));
            }
            LocalTime previousEnd = null;
            for (ScheduledPlan.Activity activity : day.activities().stream()
                    .sorted(Comparator.comparing(ScheduledPlan.Activity::startTime,
                            Comparator.nullsFirst(Comparator.naturalOrder()))).toList()) {
                SchedulablePlace place = activity.place();
                UUID activityId = activity.id();
                if (place.visitMinutes() == null) {
                    violations.add(new Issue("visit_duration_unknown", day.date(), activityId));
                }
                if (activity.startTime() == null || activity.endTime() == null
                        || !activity.endTime().isAfter(activity.startTime())) {
                    violations.add(new Issue("invalid_time_range", day.date(), activityId));
                    continue;
                }
                if (place.visitMinutes() != null &&
                        java.time.Duration.between(activity.startTime(), activity.endTime()).toMinutes()
                                != place.visitMinutes()) {
                    violations.add(new Issue("duration_mismatch", day.date(), activityId));
                }
                if (previousEnd != null && activity.startTime().isBefore(previousEnd)) {
                    violations.add(new Issue("time_overlap", day.date(), activityId));
                }
                if (previousEnd == null || activity.endTime().isAfter(previousEnd)) {
                    previousEnd = activity.endTime();
                }
                if (activity.startTime().isBefore(DAY_START) || activity.endTime().isAfter(DAY_END)
                        || place.closedDates().contains(day.date())) {
                    violations.add(new Issue("outside_opening_hours", day.date(), activityId));
                } else if (!place.openingHoursKnown()) {
                    warnings.add(new Issue("opening_hours_unknown", day.date(), activityId));
                } else {
                    boolean fits = place.openingPeriods().stream()
                            .anyMatch(p -> p.day() == day.date().getDayOfWeek()
                                    && !activity.startTime().isBefore(p.opensAt())
                                    && !activity.endTime().isAfter(p.closesAt()));
                    if (!fits) {
                        violations.add(new Issue("outside_opening_hours", day.date(), activityId));
                    }
                }
            }
        }
        if (!destinations.containsAll(requiredDestinations)) {
            violations.add(new Issue("destination_missing_day", null, null));
        }
        return new ValidationResult(violations.isEmpty(), violations, warnings);
    }

    private static boolean hasLessThanTwoHoursAtTripBoundary(LocalDate date, LocalDate firstDay,
                                                              int expectedDayCount,
                                                              LocalTime departureTime,
                                                              LocalTime returnTime) {
        boolean firstDayWithDeparture = date.equals(firstDay) && departureTime != null;
        boolean lastDayWithReturn = date.equals(firstDay.plusDays(expectedDayCount - 1L)) && returnTime != null;
        if (!firstDayWithDeparture && !lastDayWithReturn) return false;

        LocalTime availableFrom = DAY_START;
        LocalTime availableUntil = DAY_END;
        if (firstDayWithDeparture) {
            availableFrom = departureTime.isAfter(DAY_START) ? departureTime : DAY_START;
            if (availableFrom.isAfter(DAY_END)) availableFrom = DAY_END;
        }
        if (lastDayWithReturn) {
            availableUntil = returnTime.isBefore(DAY_END) ? returnTime : DAY_END;
            if (availableUntil.isBefore(DAY_START)) availableUntil = DAY_START;
        }
        long availableMinutes = Duration.between(availableFrom, availableUntil).toMinutes();
        return availableMinutes >= 0 && availableMinutes < 120;
    }

    public record Issue(String code, LocalDate date, UUID activityId) { }
    public record ValidationResult(boolean isValid, List<Issue> violations, List<Issue> warnings) {
        public ValidationResult {
            violations = List.copyOf(violations);
            warnings = List.copyOf(warnings);
        }
    }
}
