package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;
import com.aitravelplanner.planner.domain.TripFrame.DayWindow;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Bộ kiểm hợp lệ tất định (FR-BE-24, TASK-009): quyết phương án có hợp lệ không ({@code itinerary-api.md} §3.2),
 * mọi cờ hợp lệ do AI hoặc phương án tự báo đều bị bỏ qua (AC-BE-22.4). Có ≥1 vi phạm ⇒ không bao giờ hợp lệ.
 */
public final class PlanValidator {

    public ValidationResult validate(TripFrame frame, ScheduledPlan plan) {
        return validate(frame, plan, List.of());
    }

    /**
     * Như trên, có hoạt động giữ lại khi tạo lại (TASK-023 FR-T023-4): mỗi hoạt động giữ lại có đúng một bản trùng
     * ngày, giờ, địa điểm, cờ; không hoạt động nào khác mang cờ. Vi phạm chỉ giữa các hoạt động giữ lại với nhau, hoặc
     * của một hoạt động giữ lại với khung giờ, giờ mở cửa, thời lượng của chính nó, không làm phương án mất hợp lệ
     * (người dùng đã chọn giữ — A-T023-1). Nơi tự thêm không có cảnh báo giờ mở cửa: không ai biết giờ của nó (TASK-179 §6.3).
     */
    public ValidationResult validate(TripFrame frame, ScheduledPlan plan, List<RetainedActivity> retained) {
        return validate(frame, plan, retained, null, id -> false);
    }

    /**
     * Như trên, cho phương án đã gắn nhịp (TASK-162 §6.2): khi khung ngày là 07:00–22:00, nơi hợp buổi tối biết còn mở
     * được xong tới 22:00, trừ Thong thả. Chưa gắn nhịp ⇒ mọi nơi trong 08:00–21:00.
     *
     * @param pace           nhịp của phương án, {@code null} khi chưa gắn
     * @param isEveningPlace nơi giải trí, mua sắm, ẩm thực, biển, theo id địa điểm
     */
    public ValidationResult validate(TripFrame frame, ScheduledPlan plan, List<RetainedActivity> retained,
                                     OptionPace pace, Predicate<UUID> isEveningPlace) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(retained, "retained");
        Objects.requireNonNull(isEveningPlace, "isEveningPlace");
        List<Violation> violations = new ArrayList<>();
        List<Warning> warnings = new ArrayList<>();
        checkRetained(plan, retained, violations);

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
            checkActivities(frame, day, dayIndex, retained, pace, isEveningPlace, violations, warnings);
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

    private static void checkActivities(TripFrame frame, Day day, int dayIndex, List<RetainedActivity> retained,
                                        OptionPace pace, Predicate<UUID> isEveningPlace,
                                        List<Violation> violations, List<Warning> warnings) {
        Optional<DayWindow> window = frame.windowOf(dayIndex);
        List<Activity> sorted = day.activities().stream()
                .sorted(Comparator.comparing(Activity::startTime))
                .toList();
        List<Activity> earlier = new ArrayList<>();
        for (Activity activity : sorted) {
            SchedulablePlace place = activity.place();
            LocalDate date = day.date();
            if (!activity.endTime().isAfter(activity.startTime())) {
                violations.add(Violation.of(ViolationType.INVALID_TIME_RANGE, date, activity));
                continue;
            }
            Activity overlapped = latestEndingOverlap(earlier, activity);
            earlier.add(activity);
            if (overlapped != null) {
                violations.add(new Violation(ViolationType.TIME_OVERLAP, date, activity.id(), overlapped.id()));
            }
            if (activity.isRetained()) {
                // Giờ do người dùng giữ: không xét thời lượng, khung giờ, giờ mở cửa của chính nó (A-T023-1).
                if (!place.isClosedOn(date) && !place.isOpeningHoursKnown()
                        && retained.stream().noneMatch(r -> r.isCustom() && r.matches(activity))) {
                    warnings.add(new Warning(WarningType.OPENING_HOURS_UNKNOWN, date, activity.id()));
                }
                continue;
            }
            if (place.visitMinutes() == null) {
                violations.add(Violation.of(ViolationType.VISIT_DURATION_UNKNOWN, date, activity));
            }
            if (window.isEmpty() || !window.get().contains(activity.startTime(), activity.endTime())
                    || activity.startTime().isBefore(TripFrame.DAY_START)
                    || activity.endTime().isAfter(TripFrame.latestVisitEnd(pace, place,
                    isEveningPlace.test(place.id())))) {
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

    /**
     * Hoạt động trước đó chồng giờ với {@code activity}, chọn cái kết thúc muộn nhất (hoà ⇒ cái gặp trước); bỏ qua cặp
     * hai hoạt động giữ lại. Không có hoạt động giữ lại ⇒ đúng như kiểm "kết thúc muộn nhất" của TASK-009.
     */
    private static Activity latestEndingOverlap(List<Activity> earlier, Activity activity) {
        Activity found = null;
        for (Activity b : earlier) {
            if (activity.isRetained() && b.isRetained()) {
                continue;
            }
            if (activity.startTime().isBefore(b.endTime())
                    && (found == null || b.endTime().isAfter(found.endTime()))) {
                found = b;
            }
        }
        return found;
    }

    /** Mỗi hoạt động giữ lại đúng số lần nó có trong lịch trình đã lưu, nguyên ngày, giờ, địa điểm, cờ; hoạt động mang cờ phải là hoạt động giữ lại. */
    private static void checkRetained(ScheduledPlan plan, List<RetainedActivity> retained,
                                      List<Violation> violations) {
        List<Activity> all = plan.days().stream().flatMap(d -> d.activities().stream()).toList();
        Map<RetainedActivity, Long> expected = retained.stream()
                .collect(Collectors.groupingBy(r -> r, LinkedHashMap::new, Collectors.counting()));
        for (Map.Entry<RetainedActivity, Long> e : expected.entrySet()) {
            RetainedActivity r = e.getKey();
            long n = all.stream().filter(r::matches).count();
            if (n != e.getValue()) {
                violations.add(new Violation(ViolationType.RETAINED_ACTIVITY_MISMATCH, r.date(), null, null));
            }
        }
        for (Activity a : all) {
            if (a.isRetained() && retained.stream().noneMatch(r -> r.matches(a))) {
                violations.add(Violation.of(ViolationType.RETAINED_ACTIVITY_MISMATCH, a.date(), a));
            }
        }
    }

    /** Miễn ≥1 hoạt động có giờ: ngày liên tỉnh, ngày 1 tạo quá muộn, giờ tham quan còn dưới 2 giờ (AC-BE-24.4). */
    private static boolean isExemptFromEmptyDay(TripFrame frame, Day day, int dayIndex) {
        return day.isIntercityTravelDay()
                || frame.isLateCreationDay(dayIndex)
                || frame.isShortDay(dayIndex);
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
        EMPTY_DAY("empty_day"),
        /** Hoạt động giữ lại bị thiếu, lặp hoặc đổi (TASK-023). */
        RETAINED_ACTIVITY_MISMATCH("retained_activity_mismatch");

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
