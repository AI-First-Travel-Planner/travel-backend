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
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Bộ xếp giờ tất định (FR-BE-23, TASK-009): hàm thuần, không I/O, không gọi AI, không đọc đồng hồ.
 * Xếp tuần tự theo thứ tự AI chọn; mỗi địa điểm vào khoảng sớm nhất vừa thời lượng, trong giờ mở cửa đã biết
 * và giờ tham quan của ngày ({@link TripFrame#visitWindowOf}), không trước mốc buổi của nó
 * ({@link DaySelection#slots()}, TASK-039). Không xếp được thì không ép vào lịch.
 */
public final class PlanScheduler {

    /**
     * @param days                 lựa chọn theo ngày, phần tử thứ i là ngày {@code i + 1}
     * @param unknownLegBufferMins khoảng đệm khi chặng chưa xác định (OQ-BE-03, giá trị do TASK-011 truyền)
     * @param activityIds          nguồn id hoạt động (UUIDv7 ở TASK-011)
     */
    public ScheduledPlan schedule(TripFrame frame, List<DaySelection> days, int unknownLegBufferMins,
                                  Supplier<UUID> activityIds) {
        return schedule(frame, days, unknownLegBufferMins, activityIds, Map.of());
    }

    /**
     * Như trên, có hoạt động giữ lại khi tạo lại (TASK-023 FR-T023-3): hoạt động giữ lại được chép nguyên vào ngày của
     * nó; địa điểm AI chọn chỉ vào khoảng trống, cách hoạt động giữ lại liền kề ít nhất khoảng đệm chặng.
     *
     * @param retained hoạt động giữ lại theo ngày lịch (đã có id, cờ)
     */
    public ScheduledPlan schedule(TripFrame frame, List<DaySelection> days, int unknownLegBufferMins,
                                  Supplier<UUID> activityIds, Map<LocalDate, List<Activity>> retained) {
        return schedule(frame, days, unknownLegBufferMins, activityIds, retained, LegTimes.UNKNOWN);
    }

    /**
     * Như trên, có thời gian chặng nội thành (TASK-030 FR-T030-7): hai hoạt động liền nhau (kể cả hoạt động giữ lại)
     * cách nhau ít nhất thời gian chặng nếu biết, khoảng đệm nếu chưa biết. Chặng chưa biết theo {@code legs} ⇒ dùng
     * {@link DaySelection#legMinutesBefore()} như TASK-009.
     */
    public ScheduledPlan schedule(TripFrame frame, List<DaySelection> days, int unknownLegBufferMins,
                                  Supplier<UUID> activityIds, Map<LocalDate, List<Activity>> retained,
                                  LegTimes legs) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(legs, "legs");
        Objects.requireNonNull(retained, "retained");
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
            Optional<DayWindow> window = frame.visitWindowOf(dayIndex);
            List<Activity> kept = retained.getOrDefault(date, List.of()).stream()
                    .sorted(Comparator.comparing(Activity::startTime)).toList();
            List<Activity> activities = new ArrayList<>();

            LocalTime cursor = window.map(DayWindow::start).orElse(null);
            if (cursor != null && selection.intercityLeg() != null) {
                Integer travel = selection.intercityLeg().durationMinutes();
                cursor = plusMinutes(cursor, travel != null ? travel : unknownLegBufferMins);
            }

            for (int p = 0; p < selection.places().size(); p++) {
                SchedulablePlace place = selection.places().get(p);
                LocalTime slotStart = selection.slots().get(p).earliestStart();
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
                    Integer leg = legs.minutes(activities.get(activities.size() - 1).place(), place);
                    if (leg == null) {
                        leg = selection.legMinutesBefore().get(place.id());
                    }
                    earliest = plusMinutes(earliest, leg != null ? leg : unknownLegBufferMins);
                }
                // Mốc buổi là cận dưới (TASK-039 FR-T039-3): không bắt đầu trước mốc, được tràn sang buổi sau.
                if (earliest != null && slotStart != null && slotStart.isAfter(earliest)) {
                    earliest = slotStart;
                }
                LocalTime start = earliest == null ? null
                        : findStartAround(place, date, earliest, window.get().end(), kept, unknownLegBufferMins,
                        legs);
                if (start == null) {
                    dropped.add(new DroppedPlace(place, date, DropReason.NO_FITTING_SLOT));
                    continue;
                }
                LocalTime end = start.plusMinutes(place.visitMinutes());
                activities.add(new Activity(activityIds.get(), date, start, end, place));
                cursor = end;
            }
            List<Activity> merged = new ArrayList<>(kept);
            merged.addAll(activities);
            merged.sort(Comparator.comparing(Activity::startTime));
            outDays.add(new Day(date, dayIndex, selection.destinationId(), merged, selection.intercityLeg()));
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

    /**
     * Chia ngày như {@link #splitDays} nhưng mỗi ngày có hoạt động giữ lại phải thuộc đúng điểm đến của hoạt động đó
     * (TASK-023 FR-T023-2). Chia liền khối theo thứ tự, mỗi điểm đến ≥1 ngày; trong các cách chia thoả, chọn cách có tổng
     * chênh lệch số ngày so với chia đều nhỏ nhất, hoà thì cách có số ngày lớn hơn ở điểm đến đứng trước.
     *
     * @param requiredByDay điểm đến bắt buộc theo {@code dayIndex} (1-based)
     * @return rỗng khi không có cách chia nào thoả
     */
    public static Optional<List<UUID>> splitDaysRetaining(List<UUID> destinationIds, int calendarDays,
                                                         Map<Integer, UUID> requiredByDay) {
        List<UUID> even = splitDays(destinationIds, calendarDays);
        Objects.requireNonNull(requiredByDay, "requiredByDay");
        if (requiredByDay.isEmpty()) {
            return Optional.of(even);
        }
        int n = destinationIds.size();
        int[] evenCounts = new int[n];
        for (UUID d : even) {
            evenCounts[destinationIds.indexOf(d)]++;
        }
        int[][] best = {null};
        int[] bestCost = {Integer.MAX_VALUE};
        search(destinationIds, calendarDays, requiredByDay, evenCounts, new int[n], 0, 1, 0, best, bestCost);
        if (best[0] == null) {
            return Optional.empty();
        }
        List<UUID> out = new ArrayList<>(calendarDays);
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < best[0][i]; k++) {
                out.add(destinationIds.get(i));
            }
        }
        return Optional.of(List.copyOf(out));
    }

    /** Duyệt mọi cách chia liền khối (số ngày lịch nhỏ, ≤ vài chục ngày, ≤5 điểm đến); cắt nhánh vi phạm sớm. */
    private static void search(List<UUID> destinations, int calendarDays, Map<Integer, UUID> required, int[] even,
                               int[] counts, int position, int firstDay, int cost, int[][] best, int[] bestCost) {
        int n = destinations.size();
        if (position == n - 1) {
            int count = calendarDays - firstDay + 1;
            if (count < 1 || !blockAllowed(destinations.get(position), firstDay, count, required)) {
                return;
            }
            counts[position] = count;
            int total = cost + Math.abs(count - even[position]);
            if (total < bestCost[0] || (total == bestCost[0] && descendingBefore(counts, best[0]))) {
                bestCost[0] = total;
                best[0] = counts.clone();
            }
            return;
        }
        int remainingAfter = n - position - 1;
        for (int count = calendarDays - firstDay + 1 - remainingAfter; count >= 1; count--) {
            if (!blockAllowed(destinations.get(position), firstDay, count, required)) {
                continue;
            }
            counts[position] = count;
            search(destinations, calendarDays, required, even, counts, position + 1, firstDay + count,
                    cost + Math.abs(count - even[position]), best, bestCost);
        }
    }

    private static boolean blockAllowed(UUID destination, int firstDay, int count, Map<Integer, UUID> required) {
        for (int day = firstDay; day < firstDay + count; day++) {
            UUID need = required.get(day);
            if (need != null && !need.equals(destination)) {
                return false;
            }
        }
        return true;
    }

    private static boolean descendingBefore(int[] a, int[] b) {
        if (b == null) {
            return true;
        }
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                return a[i] > b[i];
            }
        }
        return false;
    }

    /**
     * Như {@link #findStart}, thêm điều kiện không chạm hoạt động giữ lại: kết thúc + chặng tới nó ≤ giờ bắt đầu của
     * nó, hoặc bắt đầu ≥ giờ kết thúc của nó + chặng từ nó (TASK-023 FR-T023-3; chặng chưa biết ⇒ đệm, TASK-030).
     */
    private static LocalTime findStartAround(SchedulablePlace place, LocalDate date, LocalTime earliest,
                                             LocalTime dayEnd, List<Activity> kept, int bufferMins, LegTimes legs) {
        LocalTime from = earliest;
        while (from != null) {
            LocalTime start = findStart(place, date, from, dayEnd);
            if (start == null) {
                return null;
            }
            long s = start.toSecondOfDay();
            long e = s + place.visitMinutes() * 60L;
            Activity blocking = null;
            int after = 0;
            for (Activity k : kept) {
                long ks = k.startTime().toSecondOfDay();
                long ke = k.endTime().toSecondOfDay();
                int toKept = legOrBuffer(legs, place, k.place(), bufferMins);
                int fromKept = legOrBuffer(legs, k.place(), place, bufferMins);
                if (e + toKept * 60L > ks && s < ke + fromKept * 60L) {
                    blocking = k;
                    after = fromKept;
                    break;
                }
            }
            if (blocking == null) {
                return start;
            }
            from = plusMinutes(blocking.endTime(), after);
        }
        return null;
    }

    private static int legOrBuffer(LegTimes legs, SchedulablePlace from, SchedulablePlace to, int bufferMins) {
        Integer m = legs.minutes(from, to);
        return m != null ? m : bufferMins;
    }

    /** Giờ bắt đầu sớm nhất ≥ {@code earliest} để cả hoạt động nằm trong một ca mở cửa và trước {@code dayEnd}. */
    static LocalTime findStart(SchedulablePlace place, LocalDate date, LocalTime earliest, LocalTime dayEnd) {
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
