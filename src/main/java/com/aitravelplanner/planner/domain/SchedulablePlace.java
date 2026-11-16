package com.aitravelplanner.planner.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Input độc lập với Place entity (TASK-008). */
public record SchedulablePlace(
        UUID id,
        String type,
        Integer visitMinutes,
        boolean openingHoursKnown,
        List<OpeningPeriod> openingPeriods,
        Set<LocalDate> closedDates) {

    public SchedulablePlace {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        openingPeriods = List.copyOf(Objects.requireNonNull(openingPeriods, "openingPeriods"));
        closedDates = Set.copyOf(Objects.requireNonNull(closedDates, "closedDates"));
        if (visitMinutes != null && visitMinutes <= 0) {
            throw new IllegalArgumentException("visitMinutes must be positive or null");
        }
    }

    /** Chỉ hỗ trợ ca trong cùng ngày; ca qua đêm chờ chốt FRS. */
    public record OpeningPeriod(DayOfWeek day, LocalTime opensAt, LocalTime closesAt) {
        public OpeningPeriod {
            Objects.requireNonNull(day, "day");
            Objects.requireNonNull(opensAt, "opensAt");
            Objects.requireNonNull(closesAt, "closesAt");
            if (!closesAt.isAfter(opensAt)) {
                throw new IllegalArgumentException("Overnight opening periods need an approved rule");
            }
        }
    }
}
