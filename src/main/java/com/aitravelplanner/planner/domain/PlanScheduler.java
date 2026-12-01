package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;
import com.aitravelplanner.planner.domain.ScheduledPlan.DropReason;
import com.aitravelplanner.planner.domain.ScheduledPlan.DroppedPlace;
import com.aitravelplanner.planner.domain.ScheduledPlan.UnscheduledReason;
import com.aitravelplanner.planner.domain.ScheduledPlan.UnscheduledSuggestion;
import com.aitravelplanner.planner.domain.TripFrame.DayWindow;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Bộ xếp giờ tất định (FR-BE-23, TASK-009): hàm thuần, không I/O, không gọi AI, không đọc đồng hồ.
 * Xếp tuần tự theo thứ tự AI chọn; mỗi địa điểm vào khoảng sớm nhất vừa thời lượng, trong giờ mở cửa đã biết
 * và khung giờ ngày. Không xếp được thì không ép vào lịch.
 */
public final class PlanScheduler {

    /**
     * @param days                 lựa chọn theo ngày, phần tử thứ i là ngày {@code i + 1}
     * @param unknownLegBufferMins khoảng đệm khi chặng chưa xác định (OQ-BE-03, giá trị do TASK-011 truyền)
     * @param activityIds          nguồn id hoạt động (UUIDv7 ở TASK-011)
     */
    public ScheduledPlan schedule(TripFrame frame, List<DaySelection> days, int unknownLegBufferMins,
                                  Supplier<UUID> activityIds) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(days, "days");
        Objects.requireNonNull(activityIds, "activityIds");
        if (unknownLegBufferMins < 0) {
            throw new IllegalArgumentException("unknownLegBufferMins must be >= 0");
        }
        List<Day> outDays = new ArrayList<>();
        List<UnscheduledSuggestion> unscheduled = new ArrayList<>();
        List<DroppedPlace> dropped = new ArrayList<>();

        for (int i = 0; i < days.size(); i++) {
            int dayIndex = i + 1;
            DaySelection selection = days.get(i);
            LocalDate date = frame.dateOf(dayIndex);
            boolean lateCreation = frame.isLateCreationDay(dayIndex);
            Optional<DayWindow> window = frame.windowOf(dayIndex);
            List<Activity> activities = new ArrayList<>();

            LocalTime cursor = window.map(DayWindow::start).orElse(null);
            if (cursor != null && selection.intercityLeg() != null) {
                Integer travel = selection.intercityLeg().durationMinutes();
                cursor = plusMinutes(cursor, travel != null ? travel : unknownLegBufferMins);
            }

            for (SchedulablePlace place : selection.places()) {
                if (place.visitMinutes() == null) {
                    unscheduled.add(new UnscheduledSuggestion(place, UnscheduledReason.VISIT_DURATION_UNKNOWN, null));
                    continue;
                }
                if (lateCreation) {
                    unscheduled.add(new UnscheduledSuggestion(place, UnscheduledReason.NO_TIME_SLOT, date));
                    continue;
                }
                if (place.isClosedOn(date)) {
                    dropped.add(new DroppedPlace(place, date, DropReason.CLOSED_ON_DATE));
                    continue;
                }
                LocalTime earliest = cursor;
                if (earliest != null && !activities.isEmpty()) {
                    Integer leg = selection.legMinutesBefore().get(place.id());
                    earliest = plusMinutes(earliest, leg != null ? leg : unknownLegBufferMins);
                }
                LocalTime start = earliest == null ? null : findStart(place, date, earliest, window.get().end());
                if (start == null) {
                    dropped.add(new DroppedPlace(place, date, DropReason.NO_FITTING_SLOT));
                    continue;
                }
                LocalTime end = start.plusMinutes(place.visitMinutes());
                activities.add(new Activity(activityIds.get(), date, start, end, place));
                cursor = end;
            }
            outDays.add(new Day(date, dayIndex, selection.destinationId(), activities, selection.intercityLeg()));
        }
        return new ScheduledPlan(outDays, unscheduled, dropped);
    }

    /**
     * Chia ngày cho các điểm đến theo thứ tự chuyến đi (FR-T009-3, AC-BE-23.6): mỗi điểm đến ≥1 ngày, tổng bằng số
     * ngày lịch; chia đều, ngày dư dồn cho các điểm đến đầu.
     *
     * @return điểm đến của từng ngày, phần tử thứ i là ngày {@code i + 1}
     */
    public static List<UUID> splitDays(List<UUID> destinationIds, int calendarDays) {
        Objects.requireNonNull(destinationIds, "destinationIds");
        int n = destinationIds.size();
        if (n == 0 || calendarDays < n) {
            throw new IllegalArgumentException("need 1.." + calendarDays + " destinations, got " + n);
        }
        int base = calendarDays / n;
        int extra = calendarDays % n;
        List<UUID> out = new ArrayList<>(calendarDays);
        for (int i = 0; i < n; i++) {
            int count = base + (i < extra ? 1 : 0);
            for (int k = 0; k < count; k++) {
                out.add(destinationIds.get(i));
            }
        }
        return List.copyOf(out);
    }

    /** Giờ bắt đầu sớm nhất ≥ {@code earliest} để cả hoạt động nằm trong một ca mở cửa và trước {@code dayEnd}. */
    private static LocalTime findStart(SchedulablePlace place, LocalDate date, LocalTime earliest, LocalTime dayEnd) {
        int minutes = place.visitMinutes();
        if (!place.isOpeningHoursKnown()) {
            return fits(earliest, minutes, dayEnd) ? earliest : null;
        }
        for (SchedulablePlace.OpeningPeriod period : place.periodsOn(date)) {
            LocalTime start = earliest.isAfter(period.opensAt()) ? earliest : period.opensAt();
            LocalTime limit = period.closesAt().isBefore(dayEnd) ? period.closesAt() : dayEnd;
            if (fits(start, minutes, limit)) {
                return start;
            }
        }
        return null;
    }

    private static boolean fits(LocalTime start, int minutes, LocalTime limit) {
        long endSecond = start.toSecondOfDay() + minutes * 60L;
        return endSecond <= limit.toSecondOfDay();
    }

    /** Cộng phút, {@code null} nếu qua nửa đêm (không còn giờ trong ngày). */
    private static LocalTime plusMinutes(LocalTime time, int minutes) {
        long second = time.toSecondOfDay() + minutes * 60L;
        return second >= 24 * 3600 ? null : LocalTime.ofSecondOfDay(second);
    }
}
