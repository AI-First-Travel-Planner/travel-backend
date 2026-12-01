package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;
import com.aitravelplanner.planner.domain.TripFrame.DayWindow;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Bộ kiểm hợp lệ tất định (FR-BE-24, TASK-009): quyết phương án có hợp lệ không ({@code itinerary-api.md} §3.2),
 * mọi cờ hợp lệ do AI hoặc phương án tự báo đều bị bỏ qua (AC-BE-22.4). Có ≥1 vi phạm ⇒ không bao giờ hợp lệ.
 */
public final class PlanValidator {

    public ValidationResult validate(TripFrame frame, ScheduledPlan plan) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(plan, "plan");
        List<Violation> violations = new ArrayList<>();
        List<Warning> warnings = new ArrayList<>();

        if (plan.days().size() != frame.calendarDays()) {
            violations.add(Violation.ofPlan(ViolationType.DAY_COUNT_MISMATCH));
        }
        checkDestinationSplit(frame, plan, violations);

        for (int i = 0; i < plan.days().size(); i++) {
            Day day = plan.days().get(i);
            int dayIndex = i + 1;
            if (!day.date().equals(frame.dateOf(dayIndex)) || day.dayIndex() != dayIndex) {
                violations.add(new Violation(ViolationType.DAY_DATE_MISMATCH, day.date(), null, null));
            }
            checkActivities(frame, day, dayIndex, violations, warnings);
            if (day.activities().isEmpty() && !isExemptFromEmptyDay(frame, day, dayIndex)) {
                violations.add(new Violation(ViolationType.EMPTY_DAY, day.date(), null, null));
            }
        }
        return new ValidationResult(violations.isEmpty(), violations, warnings);
    }

    /** Mỗi điểm đến của chuyến đi ≥1 ngày, chỉ điểm đến của chuyến đi, đúng thứ tự (AC-BE-23.6). */
    private static void checkDestinationSplit(TripFrame frame, ScheduledPlan plan, List<Violation> violations) {
        List<UUID> order = frame.destinationIds();
        Set<UUID> seen = new HashSet<>();
        int lastPosition = -1;
        boolean ok = true;
        for (Day day : plan.days()) {
            int position = order.indexOf(day.destinationId());
            if (position < lastPosition || position < 0) {
                ok = false;
            }
            lastPosition = Math.max(lastPosition, position);
            seen.add(day.destinationId());
        }
        if (!ok || !seen.containsAll(order)) {
            violations.add(Violation.ofPlan(ViolationType.DESTINATION_SPLIT_INVALID));
        }
    }

    private static void checkActivities(TripFrame frame, Day day, int dayIndex, List<Violation> violations,
                                        List<Warning> warnings) {
        Optional<DayWindow> window = frame.windowOf(dayIndex);
        List<Activity> sorted = day.activities().stream()
                .sorted(Comparator.comparing(Activity::startTime))
                .toList();
        Activity latestEnding = null;
        for (Activity activity : sorted) {
            SchedulablePlace place = activity.place();
            LocalDate date = day.date();
            if (!activity.endTime().isAfter(activity.startTime())) {
                violations.add(Violation.of(ViolationType.INVALID_TIME_RANGE, date, activity));
                continue;
            }
            if (place.visitMinutes() == null) {
                violations.add(Violation.of(ViolationType.VISIT_DURATION_UNKNOWN, date, activity));
            }
            if (latestEnding != null && activity.startTime().isBefore(latestEnding.endTime())) {
                violations.add(new Violation(ViolationType.TIME_OVERLAP, date, activity.id(), latestEnding.id()));
            }
            if (latestEnding == null || activity.endTime().isAfter(latestEnding.endTime())) {
                latestEnding = activity;
            }
            if (window.isEmpty() || !window.get().contains(activity.startTime(), activity.endTime())) {
                violations.add(Violation.of(ViolationType.OUTSIDE_DAY_WINDOW, date, activity));
            }
            if (place.isClosedOn(date)) {
                violations.add(Violation.of(ViolationType.OUTSIDE_OPENING_HOURS, date, activity));
            } else if (!place.isOpeningHoursKnown()) {
                warnings.add(new Warning(WarningType.OPENING_HOURS_UNKNOWN, date, activity.id()));
            } else if (place.periodsOn(date).stream()
                    .noneMatch(p -> p.covers(activity.startTime(), activity.endTime()))) {
                violations.add(Violation.of(ViolationType.OUTSIDE_OPENING_HOURS, date, activity));
            }
        }
    }

    /** Miễn ≥1 hoạt động có giờ: ngày liên tỉnh, ngày 1 tạo sau 20:00, khung giờ dưới 2 giờ do giờ đi/về (AC-BE-24.4). */
    private static boolean isExemptFromEmptyDay(TripFrame frame, Day day, int dayIndex) {
        return day.isIntercityTravelDay()
                || frame.isLateCreationDay(dayIndex)
                || frame.isShortWindowDueToDepartureOrReturn(dayIndex);
    }

    /** Loại vi phạm. Contract chỉ lộ {@code time_overlap}, {@code outside_opening_hours} (§3.2); còn lại nội bộ. */
    public enum ViolationType {
        DAY_COUNT_MISMATCH("day_count_mismatch"),
        DAY_DATE_MISMATCH("day_date_mismatch"),
        DESTINATION_SPLIT_INVALID("destination_split_invalid"),
        TIME_OVERLAP("time_overlap"),
        OUTSIDE_OPENING_HOURS("outside_opening_hours"),
        OUTSIDE_DAY_WINDOW("outside_day_window"),
        VISIT_DURATION_UNKNOWN("visit_duration_unknown"),
        INVALID_TIME_RANGE("invalid_time_range"),
        EMPTY_DAY("empty_day");

        private final String value;

        ViolationType(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public enum WarningType {
        OPENING_HOURS_UNKNOWN("opening_hours_unknown");

        private final String value;

        WarningType(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    /**
     * @param date              {@code null} với vi phạm cấp phương án
     * @param activityId        {@code null} với vi phạm cấp ngày/phương án
     * @param relatedActivityId hoạt động chồng giờ, chỉ khi {@code TIME_OVERLAP}
     */
    public record Violation(ViolationType type, LocalDate date, UUID activityId, UUID relatedActivityId) {

        static Violation ofPlan(ViolationType type) {
            return new Violation(type, null, null, null);
        }

        static Violation of(ViolationType type, LocalDate date, Activity activity) {
            return new Violation(type, date, activity.id(), null);
        }
    }

    public record Warning(WarningType type, LocalDate date, UUID activityId) {
    }

    public record ValidationResult(boolean isValid, List<Violation> violations, List<Warning> warnings) {

        public ValidationResult {
            violations = List.copyOf(violations);
            warnings = List.copyOf(warnings);
            if (isValid && !violations.isEmpty()) {
                throw new IllegalArgumentException("a plan with violations is never valid");
            }
        }
    }
}
