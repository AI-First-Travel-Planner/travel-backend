package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;
import com.aitravelplanner.planner.domain.TripFrame.DayWindow;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Lấp khoảng trống dài giữa hai hoạt động (TASK-042, AC-BE-23.10) và sau hoạt động cuối ngày (TASK-104, AC-BE-23.11)
 * bằng địa điểm dự phòng AI đề xuất. Hàm thuần: AI chọn địa điểm, ở đây quyết có chèn không và lúc mấy giờ. Không dời,
 * không bỏ hoạt động đã có.
 */
public final class GapFiller {

    /** Trống từ mức này (đã trừ chặng) thì lấp (Bình chốt 12/12/2026). */
    static final int MIN_GAP_MINUTES = 120;
    /** Tính chung giữa ngày và cuối ngày (TASK-104 FR-T104-4). */
    static final int MAX_INSERTED_PER_DAY = 2;
    /** Hoạt động cuối xong trước giờ này thì lấp cuối ngày (TASK-104 FR-T104-1). */
    static final LocalTime DAY_END_BEFORE = LocalTime.of(17, 0);
    /** Giờ ăn trưa: giữ ít nhất {@value #LUNCH_MINUTES} phút trống liền nhau trong khoảng này (FR-T042-3b). */
    static final LocalTime LUNCH_FROM = LocalTime.of(11, 0);
    static final LocalTime LUNCH_TO = LocalTime.of(14, 0);
    static final int LUNCH_MINUTES = 60;
    /** Giờ ăn tối: giữ như bữa trưa (TASK-080 FR-T080-3). */
    static final LocalTime DINNER_FROM = LocalTime.of(17, 0);
    static final LocalTime DINNER_TO = LocalTime.of(21, 0);

    private final TripFrame frame;
    private final int bufferMins;
    private final LegTimes estimate;
    private final LegTimes legs;
    private final Set<UUID> own;
    private final List<Set<UUID>> others;
    private final Supplier<UUID> activityIds;
    private final List<UUID> inserted = new ArrayList<>();

    /** @param inserted id địa điểm đã chèn, theo thứ tự chèn */
    public record Result(ScheduledPlan plan, List<UUID> inserted) {

        public Result {
            Objects.requireNonNull(plan, "plan");
            inserted = List.copyOf(inserted);
        }
    }

    private GapFiller(TripFrame frame, int bufferMins, LegTimes estimate, LegTimes legs, Set<UUID> own,
                      List<Set<UUID>> others, Supplier<UUID> activityIds) {
        this.frame = frame;
        this.bufferMins = bufferMins;
        this.estimate = estimate;
        this.legs = legs;
        this.own = new HashSet<>(own);
        this.others = others;
        this.activityIds = activityIds;
    }

    /**
     * @param extras               địa điểm dự phòng theo ngày, phần tử thứ i là ngày {@code i + 1}, theo độ ưu tiên
     * @param caps                 số nơi tối đa của từng ngày theo nhịp đi, tính cả nơi đang có (TASK-138 FR-T138-3)
     * @param unknownLegBufferMins khoảng đệm khi chặng chưa xác định
     * @param estimate             thời gian chặng ước lượng, không dài hơn thực tế; loại sớm địa điểm chắc chắn không
     *                             vừa để không gọi {@code legs}
     * @param legs                 thời gian chặng bộ xếp giờ đã dùng
     * @param own                  mọi địa điểm đã chọn của phương án này, kể cả địa điểm không xếp được
     * @param others               bộ địa điểm của từng phương án còn lại, để không dùng lại quá nửa; rỗng khi
     *                             không đủ địa điểm để làm khác (TASK-139 FR-T139-6)
     */
    public static Result fill(TripFrame frame, ScheduledPlan plan, List<List<SchedulablePlace>> extras,
                              List<Integer> caps, int unknownLegBufferMins, LegTimes estimate, LegTimes legs,
                              Set<UUID> own, List<Set<UUID>> others, Supplier<UUID> activityIds) {
        GapFiller filler = new GapFiller(frame, unknownLegBufferMins, estimate, legs, own, others, activityIds);
        List<Day> days = new ArrayList<>();
        for (int i = 0; i < plan.days().size(); i++) {
            days.add(filler.fillDay(plan.days().get(i), extras.get(i), caps.get(i), 0));
        }
        return filler.result(plan, days);
    }

    /**
     * Chèn địa điểm dự phòng sau hoạt động cuối của ngày hết lịch sớm (TASK-104). Chạy sau {@link #fill}. Địa điểm lấy
     * từ {@code extras} của chính ngày đó, rồi của các ngày khác cùng điểm đến theo thứ tự ngày. Tham số như
     * {@link #fill}.
     *
     * @param midDay id địa điểm {@link #fill} đã chèn vào phương án này, tính chung vào giới hạn mỗi ngày
     */
    public static Result fillDayEnds(TripFrame frame, ScheduledPlan plan, List<List<SchedulablePlace>> extras,
                                     List<Integer> caps, Set<UUID> midDay, int unknownLegBufferMins,
                                     LegTimes estimate, LegTimes legs, Set<UUID> own, List<Set<UUID>> others, Supplier<UUID> activityIds) {
        GapFiller filler = new GapFiller(frame, unknownLegBufferMins, estimate, legs, own, others, activityIds);
        List<Day> days = new ArrayList<>();
        for (int i = 0; i < plan.days().size(); i++) {
            Day day = plan.days().get(i);
            List<SchedulablePlace> pool = new ArrayList<>(extras.get(i));
            for (int j = 0; j < plan.days().size(); j++) {
                if (j != i && plan.days().get(j).destinationId().equals(day.destinationId())) {
                    pool.addAll(extras.get(j));
                }
            }
            days.add(filler.fillDayEnd(day, pool, caps.get(i), countOf(day, midDay)));
        }
        return filler.result(plan, days);
    }

    /**
     * Lấp bằng địa điểm trong danh mục khi địa điểm dự phòng AI đề xuất không đủ (TASK-105): giữa ngày rồi cuối ngày,
     * cùng luật với {@link #fill} và {@link #fillDayEnds}. Chạy sau cả hai. Tham số như {@link #fill}.
     *
     * @param catalog  địa điểm trong danh mục theo ngày, cùng điểm đến với ngày, theo độ ưu tiên
     * @param inserted id địa điểm đã chèn vào phương án này, tính chung vào giới hạn mỗi ngày
     */
    public static Result fillFromCatalog(TripFrame frame, ScheduledPlan plan, List<List<SchedulablePlace>> catalog,
                                         List<Integer> caps, Set<UUID> inserted, int unknownLegBufferMins,
                                         LegTimes estimate, LegTimes legs, Set<UUID> own, List<Set<UUID>> others,
                                         Supplier<UUID> activityIds) {
        GapFiller filler = new GapFiller(frame, unknownLegBufferMins, estimate, legs, own, others, activityIds);
        List<Day> days = new ArrayList<>();
        for (int i = 0; i < plan.days().size(); i++) {
            Day before = plan.days().get(i);
            int count = countOf(before, inserted);
            Day middle = filler.fillDay(before, catalog.get(i), caps.get(i), count);
            count += middle.activities().size() - before.activities().size();
            days.add(filler.fillDayEnd(middle, catalog.get(i), caps.get(i), count));
        }
        return filler.result(plan, days);
    }

    /**
     * Thay một hoạt động bằng địa điểm đầu tiên trong {@code pool} vừa chỗ của nó (TASK-144 §6.2), giữ id hoạt động, không
     * dời hoạt động khác. Ưu tiên bắt đầu từ giờ cũ, không được thì sớm hơn.
     *
     * @param accept điều kiện thêm của người gọi trên ngày sau khi thay
     * @return ngày sau khi thay; rỗng khi không địa điểm nào vừa
     */
    public static Optional<Day> replace(TripFrame frame, Day day, Activity old, List<SchedulablePlace> pool,
                                        Predicate<Day> accept, int unknownLegBufferMins,
                                        LegTimes estimate, LegTimes legs) {
        GapFiller filler = new GapFiller(frame, unknownLegBufferMins, estimate, legs, Set.of(), List.of(), old::id);
        DayWindow window = frame.visitWindowOf(day.dayIndex()).orElse(null);
        if (window == null) {
            return Optional.empty();
        }
        List<Activity> acts = sorted(day);
        int at = acts.indexOf(old);
        List<Activity> rest = new ArrayList<>(acts);
        rest.remove(at);
        Activity before = at == 0 ? null : latestEnding(rest.subList(0, at));
        Activity after = at == rest.size() ? null : rest.get(at);
        int to = seconds(window.end());
        for (SchedulablePlace place : pool) {
            if (place.visitMinutes() == null || place.isClosedOn(day.date())) {
                continue;
            }
            for (int from : new int[] {seconds(old.startTime()), filler.dayStart(day, window)}) {
                if (filler.start(day, before, after, place, estimate, from, to) == null) {
                    continue;
                }
                LocalTime start = filler.start(day, before, after, place, legs, from, to);
                if (start == null) {
                    continue;
                }
                List<Activity> trial = new ArrayList<>(rest);
                trial.add(at, new Activity(old.id(), day.date(), start, start.plusMinutes(place.visitMinutes()), place));
                Day changed = new Day(day.date(), day.dayIndex(), day.destinationId(), trial, day.intercityLeg());
                if (filler.losesBreak(acts, trial, LUNCH_FROM, LUNCH_TO)
                        || filler.losesBreak(acts, trial, DINNER_FROM, DINNER_TO) || !accept.test(changed)) {
                    continue;
                }
                return Optional.of(changed);
            }
        }
        return Optional.empty();
    }

    private static int countOf(Day day, Set<UUID> placeIds) {
        return (int) day.activities().stream().filter(a -> placeIds.contains(a.place().id())).count();
    }

    private Result result(ScheduledPlan plan, List<Day> days) {
        return new Result(inserted.isEmpty() ? plan
                : new ScheduledPlan(days, plan.unscheduledSuggestions(), plan.dropped()), inserted);
    }

    /** Số địa điểm được chèn tối đa trong ngày, gồm cả số đã chèn: không quá giới hạn chung và trần của nhịp. */
    private static int mostInserted(Day day, int cap, int alreadyInserted) {
        return Math.min(MAX_INSERTED_PER_DAY, alreadyInserted + Math.max(0, cap - OptionPace.placesIn(day)));
    }

    private Day fillDayEnd(Day day, List<SchedulablePlace> extras, int cap, int alreadyInserted) {
        Optional<DayWindow> window = frame.visitWindowOf(day.dayIndex());
        if (window.isEmpty() || day.activities().isEmpty()) {
            return day;
        }
        int to = seconds(window.get().end());
        List<Activity> acts = sorted(day);
        int count = alreadyInserted;
        int most = mostInserted(day, cap, alreadyInserted);
        while (count < most) {
            Activity last = latestEnding(acts);
            if (!last.endTime().isBefore(DAY_END_BEFORE) || to - seconds(last.endTime()) < MIN_GAP_MINUTES * 60) {
                break;
            }
            Activity found = firstFitting(day, acts, acts.size(), last, null, extras, dayStart(day, window.get()), to);
            if (found == null) {
                break;
            }
            acts.add(found);
            own.add(found.place().id());
            inserted.add(found.place().id());
            count++;
        }
        return count == alreadyInserted ? day
                : new Day(day.date(), day.dayIndex(), day.destinationId(), acts, day.intercityLeg());
    }

    private Day fillDay(Day day, List<SchedulablePlace> extras, int cap, int alreadyInserted) {
        Optional<DayWindow> window = frame.visitWindowOf(day.dayIndex());
        if (window.isEmpty() || extras.isEmpty()) {
            return day;
        }
        int from = dayStart(day, window.get());
        int to = seconds(window.get().end());
        List<Activity> acts = sorted(day);
        int count = alreadyInserted;
        int most = mostInserted(day, cap, alreadyInserted);
        int i = 1;
        while (i < acts.size() && count < most) {
            Activity before = latestEnding(acts.subList(0, i));
            Activity after = acts.get(i);
            Activity found = null;
            if (seconds(after.startTime()) - seconds(before.endTime()) - legSeconds(legs, before.place(),
                    after.place()) >= MIN_GAP_MINUTES * 60) {
                found = firstFitting(day, acts, i, before, after, extras, from, to);
            }
            if (found == null) {
                i++;
                continue;
            }
            // Giữ nguyên i: xét lại phần trống còn lại trước địa điểm vừa chèn.
            acts.add(i, found);
            own.add(found.place().id());
            inserted.add(found.place().id());
            count++;
        }
        return count == alreadyInserted ? day
                : new Day(day.date(), day.dayIndex(), day.destinationId(), acts, day.intercityLeg());
    }

    /** Đầu giờ tham quan của ngày, sau chặng liên tỉnh nếu có. */
    private int dayStart(Day day, DayWindow window) {
        int from = seconds(window.start());
        if (day.intercityLeg() != null) {
            Integer travel = day.intercityLeg().durationMinutes();
            from += 60 * (travel != null ? travel : bufferMins);
        }
        return from;
    }

    private static List<Activity> sorted(Day day) {
        List<Activity> acts = new ArrayList<>(day.activities());
        acts.sort(Comparator.comparing(Activity::startTime).thenComparing(Activity::endTime));
        return acts;
    }

    /** @param after hoạt động kế tiếp; {@code null} khi chèn vào cuối ngày */
    private Activity firstFitting(Day day, List<Activity> acts, int position, Activity before, Activity after,
                                  List<SchedulablePlace> extras, int from, int to) {
        for (SchedulablePlace place : extras) {
            if (own.contains(place.id()) || place.visitMinutes() == null || place.isClosedOn(day.date())
                    || others.stream().anyMatch(o -> OptionDiversity.wouldReuseMoreThanHalf(own, o, place.id()))
                    || start(day, before, after, place, estimate, from, to) == null) {
                continue;
            }
            LocalTime start = start(day, before, after, place, legs, from, to);
            if (start == null) {
                continue;
            }
            List<Activity> trial = new ArrayList<>(acts);
            // Id thật chỉ lấy khi chắc chắn chèn.
            trial.add(position, new Activity(place.id(), day.date(), start, start.plusMinutes(place.visitMinutes()),
                    place));
            if (losesBreak(acts, trial, LUNCH_FROM, LUNCH_TO) || losesBreak(acts, trial, DINNER_FROM, DINNER_TO)) {
                continue;
            }
            return new Activity(activityIds.get(), day.date(), start, start.plusMinutes(place.visitMinutes()), place);
        }
        return null;
    }

    /** Giờ bắt đầu sớm nhất vừa hai chặng, giờ mở cửa và khung giờ ngày; {@code null} khi không vừa. */
    private LocalTime start(Day day, Activity before, Activity after, SchedulablePlace place, LegTimes times, int from,
                            int to) {
        int earliest = before == null ? from
                : Math.max(from, seconds(before.endTime()) + legSeconds(times, before.place(), place));
        int latest = after == null ? to
                : Math.min(to, seconds(after.startTime()) - legSeconds(times, place, after.place()));
        return earliest >= latest ? null : PlanScheduler.findStart(place, day.date(),
                LocalTime.ofSecondOfDay(earliest), LocalTime.ofSecondOfDay(latest));
    }

    /** Ngày đang có giờ ăn trong khung mà chèn xong thì mất. */
    private boolean losesBreak(List<Activity> acts, List<Activity> trial, LocalTime from, LocalTime to) {
        return hasBreak(acts, from, to) && !hasBreak(trial, from, to);
    }

    /**
     * Có ít nhất {@value #LUNCH_MINUTES} phút trống liền nhau trong {@code from}–{@code to}, tính từ lúc tới nơi kế
     * tiếp.
     */
    private boolean hasBreak(List<Activity> acts, LocalTime from, LocalTime to) {
        int free = seconds(from);
        Activity before = null;
        for (Activity a : acts) {
            int arrival = before == null ? free
                    : seconds(before.endTime()) + legSeconds(legs, before.place(), a.place());
            if (isBreak(arrival, seconds(a.startTime()), from, to)) {
                return true;
            }
            before = before == null || a.endTime().isAfter(before.endTime()) ? a : before;
        }
        return isBreak(before == null ? free : seconds(before.endTime()), seconds(to), from, to);
    }

    private static boolean isBreak(int start, int end, LocalTime from, LocalTime to) {
        return Math.min(end, seconds(to)) - Math.max(start, seconds(from)) >= LUNCH_MINUTES * 60;
    }

    /** Hoạt động giữ lại có thể chồng nhau ⇒ khoảng trống tính từ hoạt động kết thúc muộn nhất. */
    private static Activity latestEnding(List<Activity> acts) {
        return acts.stream().max(Comparator.comparing(Activity::endTime)).orElseThrow();
    }

    private int legSeconds(LegTimes times, SchedulablePlace a, SchedulablePlace b) {
        Integer minutes = times.minutes(a, b);
        return 60 * (minutes != null ? minutes : bufferMins);
    }

    private static int seconds(LocalTime time) {
        return time.toSecondOfDay();
    }
}
