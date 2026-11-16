package com.aitravelplanner.planner.domain;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Thuật toán xếp giờ tất định, không I/O, không gọi AI, không đọc đồng hồ hệ thống. */
public final class PlanScheduler {
    private static final LocalTime DAY_START = LocalTime.of(8, 0);
    private static final LocalTime DAY_END = LocalTime.of(21, 0);
    private static final LocalTime LATE_CUTOFF = LocalTime.of(20, 0);

    public ScheduledPlan schedule(List<DaySelection> selections, LocalDate today,
                                  LocalTime now, int unknownTravelBufferMinutes) {
        Objects.requireNonNull(selections, "selections");
        Objects.requireNonNull(today, "today");
        Objects.requireNonNull(now, "now");
        if (unknownTravelBufferMinutes < 0) {
            throw new IllegalArgumentException("unknownTravelBufferMinutes must be >= 0");
        }

        List<ScheduledPlan.Day> days = new ArrayList<>();
        List<ScheduledPlan.UnscheduledSuggestion> unscheduled = new ArrayList<>();

        for (int dayIndex = 0; dayIndex < selections.size(); dayIndex++) {
            DaySelection selection = selections.get(dayIndex);
            LocalTime beginning = max(DAY_START, selection.departureTime());
            if (dayIndex == 0 && selection.date().equals(today) && selection.departureTime() == null) {
                beginning = max(beginning, roundUpHalfHour(now));
            }
            LocalTime ending = min(DAY_END, selection.returnTime());
            boolean lateFirstDay = dayIndex == 0 && selection.date().equals(today)
                    && selection.departureTime() == null && now.isAfter(LATE_CUTOFF);

            List<ScheduledPlan.Activity> activities = new ArrayList<>();
            LocalTime cursor = beginning;
            for (int i = 0; i < selection.places().size(); i++) {
                SchedulablePlace place = selection.places().get(i);
                String reason = null;
                if (place.visitMinutes() == null) {
                    reason = "visit_duration_unknown";
                } else if (lateFirstDay || !cursor.isBefore(ending)) {
                    reason = "no_time_slot";
                } else if (place.closedDates().contains(selection.date())) {
                    reason = "no_time_slot";
                } else {
                    int travelMinutes = activities.isEmpty() ? 0
                            : selection.travelMinutesBefore().getOrDefault(place.id(), unknownTravelBufferMinutes);
                    LocalTime earliest = plusMinutesOrNull(cursor, travelMinutes);
                    LocalTime start = earliest == null ? null : findStart(place, selection.date(), earliest, ending);
                    LocalTime end = start == null ? null : plusMinutesOrNull(start, place.visitMinutes());
                    if (start == null || end == null || end.isAfter(ending)) {
                        reason = "no_time_slot";
                    } else {
                        // Tất định: cùng input luôn cho cùng id.
                        String key = selection.date() + ":" + place.id() + ":" + i;
                        UUID id = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
                        activities.add(new ScheduledPlan.Activity(id, place, start, end));
                        cursor = end;
                    }
                }
                if (reason != null) {
                    unscheduled.add(new ScheduledPlan.UnscheduledSuggestion(place.id(), selection.date(), reason));
                }
            }
            days.add(new ScheduledPlan.Day(selection.date(), selection.destinationId(),
                    selection.intercityTravelDay(), activities));
        }
        return new ScheduledPlan(days, unscheduled);
    }

    private static LocalTime findStart(SchedulablePlace place, LocalDate date,
                                       LocalTime earliest, LocalTime dayEnd) {
        if (!place.openingHoursKnown()) {
            LocalTime end = plusMinutesOrNull(earliest, place.visitMinutes());
            return end != null && !end.isAfter(dayEnd) ? earliest : null;
        }
        return place.openingPeriods().stream()
                .filter(p -> p.day() == date.getDayOfWeek())
                .sorted(Comparator.comparing(SchedulablePlace.OpeningPeriod::opensAt))
                .map(p -> {
                    LocalTime start = max(earliest, p.opensAt());
                    LocalTime end = plusMinutesOrNull(start, place.visitMinutes());
                    return end != null && !end.isAfter(p.closesAt()) && !end.isAfter(dayEnd) ? start : null;
                })
                .filter(Objects::nonNull)
                .findFirst().orElse(null);
    }

    private static LocalTime roundUpHalfHour(LocalTime value) {
        int total = value.toSecondOfDay();
        int rounded = ((total + 1799) / 1800) * 1800;
        return rounded >= 86400 ? LocalTime.MAX : LocalTime.ofSecondOfDay(rounded);
    }

    private static LocalTime plusMinutesOrNull(LocalTime value, int minutes) {
        long second = value.toSecondOfDay() + minutes * 60L;
        return second >= 86400 ? null : LocalTime.ofSecondOfDay(second);
    }

    private static LocalTime max(LocalTime first, LocalTime optional) {
        return optional == null || first.isAfter(optional) ? first : optional;
    }

    private static LocalTime min(LocalTime first, LocalTime optional) {
        return optional == null || first.isBefore(optional) ? first : optional;
    }
}
