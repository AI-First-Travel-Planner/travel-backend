package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.DayAnchors.Anchor;
import com.aitravelplanner.planner.domain.DayAnchors.Kind;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static com.aitravelplanner.planner.domain.DayAnchors.ceil;
import static com.aitravelplanner.planner.domain.DayAnchors.legOrBuffer;
import static com.aitravelplanner.planner.domain.DayAnchors.minutes;
import static com.aitravelplanner.planner.domain.DayAnchors.remainingTravel;
import static com.aitravelplanner.planner.domain.DayAnchors.time;

/**
 * Rải các nơi đã chọn của một ngày qua sáng, chiều, tối quanh các quãng ở {@link DayAnchors} (TASK-161, AC-BE-23.17):
 * chỉ dời giờ, không thêm, không bỏ nơi nào. Hàm thuần, tất định.
 *
 * <p>Xếp trên lưới 15 phút bằng quy hoạch động, chọn cách có tổng điểm phạt thấp nhất (§6.2). Giữ thứ tự đang có trước,
 * bỏ dần các quãng phụ; chỉ đổi thứ tự khi giữ thì không xếp được (§6.3). Không được nữa thì giữ giờ cũ.
 */
public final class DaySpreader {

    /** Nhiều nơi hơn thì không thử đổi thứ tự: 4 nơi đã là 24 thứ tự. */
    static final int MAX_REORDERED_PLACES = 4;

    // Điểm phạt §6.2, nhân đôi để mức 1,5 là số nguyên.
    private static final int WAIT_PER_MINUTE = 2;
    private static final int FREE_WAIT_MINUTES = 30;
    private static final int LONG_WAIT_MINUTES = 120;
    private static final int LONG_WAIT = 600;
    private static final int LATE_START_PER_MINUTE = 3;
    private static final int LATE_START = 9 * 60 + 30;
    private static final int EARLY_END_PER_MINUTE = 3;
    private static final int EARLY_END = 17 * 60 + 30;
    private static final int BEFORE_DAY_END = 30;
    private static final int TRAVEL_PER_MINUTE = 3;
    private static final int NIGHT = 120;
    private static final int NIGHT_FROM = 19 * 60;

    /** Chưa biết giờ mở cửa thì phải xong trước giờ này. */
    private static final int UNKNOWN_HOURS_END = 18 * 60;

    /** Quãng bỏ dần khi không đủ chỗ (§6.1); bữa trưa, bữa tối không bao giờ bỏ. */
    private static final List<Set<Kind>> DROPPED = List.of(Set.of(), Set.of(Kind.CAFE),
            Set.of(Kind.CAFE, Kind.CHECK_IN, Kind.CHECK_OUT),
            Set.of(Kind.CAFE, Kind.CHECK_IN, Kind.CHECK_OUT, Kind.BREAKFAST));

    public enum Outcome {
        /** Ngày không có nơi nào dời được. */
        NOTHING_TO_SPREAD,
        /** Dời giờ, giữ thứ tự. */
        SPREAD,
        /** Dời giờ và đổi thứ tự. */
        REORDERED,
        /** Không xếp được: giữ giờ và thứ tự cũ. */
        KEPT
    }

    /** Quãng đã chừa, có giờ; chỉ dùng nội bộ, không trả qua API. */
    public record PlacedAnchor(Kind kind, LocalTime start, LocalTime end) {
    }

    /** @param anchors quãng đã chừa theo giờ; rỗng khi giữ giờ cũ */
    public record Result(Day day, Outcome outcome, List<PlacedAnchor> anchors) {

        public Result {
            anchors = List.copyOf(anchors);
        }
    }

    private DaySpreader() {
    }

    /**
     * @param slots          buổi của từng hoạt động không phải giữ lại, theo id hoạt động; mốc buổi là cận dưới (AC-BE-23.8)
     * @param isEveningPlace nơi hợp để đi sau 19:00: giải trí, mua sắm, ẩm thực, biển
     * @param pace           nhịp của phương án: Thong thả không xong sau 21:00; {@code null} ⇒ như Thong thả
     * @param bufferMins     khoảng đệm khi chưa biết thời gian chặng, và quanh mỗi quãng chừa
     * @param estimate       thời gian chặng ước lượng, dùng khi thử thứ tự khác để không hỏi tuyến
     * @param legs           thời gian chặng thật; chỉ hỏi các cặp liền nhau của thứ tự đang có và thứ tự được chọn
     */
    public static Result spread(Day day, DayAnchors anchors, Map<UUID, DaySlot> slots, Predicate<UUID> isEveningPlace,
                                OptionPace pace, int bufferMins, LegTimes estimate, LegTimes legs) {
        Objects.requireNonNull(day, "day");
        List<Activity> current = DayAnchors.sorted(day.activities());
        List<Activity> places = current.stream().filter(a -> !a.isRetained()).toList();
        if (places.isEmpty()) {
            return new Result(day, Outcome.NOTHING_TO_SPREAD, List.of());
        }
        List<Activity> kept = current.stream().filter(Activity::isRetained).toList();
        Search search = new Search(day, anchors, kept, slots, isEveningPlace, pace, bufferMins);

        Solution same = search.solve(places, current, 0, legs);
        if (same != null) {
            return search.result(same, Outcome.SPREAD);
        }
        if (places.size() <= MAX_REORDERED_PLACES) {
            Solution other = search.bestOtherOrder(places, current, estimate);
            Solution checked = other == null ? null
                    : search.solve(other.places(), other.order(), other.level(), legs);
            if (checked != null) {
                return search.result(checked, Outcome.REORDERED);
            }
        }
        return new Result(day, Outcome.KEPT, List.of());
    }

    /** Như trên, không nơi nào xong sau 21:00. */
    public static Result spread(Day day, DayAnchors anchors, Map<UUID, DaySlot> slots, Predicate<UUID> isEveningPlace,
                                int bufferMins, LegTimes estimate, LegTimes legs) {
        return spread(day, anchors, slots, isEveningPlace, null, bufferMins, estimate, legs);
    }

    /** Một cách xếp trọn ngày. {@code level}: chỉ số trong {@link #DROPPED}. */
    private record Solution(int level, Step last, List<Activity> places) {

        /** Mọi hoạt động theo giờ, gồm cả hoạt động giữ lại. */
        List<Activity> order() {
            return last.chain().stream().filter(s -> s.activity != null).map(s -> s.activity).toList();
        }

        /** Điểm thấp hơn, rồi bắt đầu sớm hơn, rồi {@code id} nhỏ hơn. */
        boolean isBetterThan(Solution other) {
            int c = other == null ? -1 : last.compareTo(other.last);
            for (int i = 0; c == 0 && i < places.size(); i++) {
                c = places.get(i).place().id().compareTo(other.places.get(i).place().id());
            }
            return c < 0;
        }
    }

    /**
     * Một mục vừa đặt và mọi mục trước nó.
     *
     * @param activity  hoạt động vừa đặt, {@code null} khi là quãng chừa
     * @param end       giờ kết thúc muộn nhất tới lúc này
     * @param from      hoạt động gần nhất, để tính thời gian đi tới hoạt động kế tiếp; {@code null} khi chưa có
     * @param travelled phút đã đi kể từ {@code from} qua các quãng chừa
     */
    private record Step(Step before, Activity activity, Anchor anchor, int start, int end, Activity from,
                        int travelled, long penalty) {

        List<Step> chain() {
            List<Step> out = new ArrayList<>();
            for (Step s = this; s.before != null; s = s.before) {
                out.add(0, s);
            }
            return out;
        }

        int compareTo(Step other) {
            return penalty != other.penalty ? Long.compare(penalty, other.penalty)
                    : compareStarts(this, other);
        }

        /** So giờ bắt đầu của từng hoạt động, từ đầu ngày. Hai bên có cùng số hoạt động. */
        private static int compareStarts(Step a, Step b) {
            a = lastActivity(a);
            b = lastActivity(b);
            if (a == null || b == null || a == b) {
                return 0;
            }
            int earlier = compareStarts(a.before, b.before);
            return earlier != 0 ? earlier : Integer.compare(a.start, b.start);
        }

        private static Step lastActivity(Step s) {
            while (s != null && s.activity == null) {
                s = s.before;
            }
            return s;
        }
    }

    /** Hai cách xếp cùng khoá thì phần còn lại của ngày như nhau ⇒ chỉ giữ cách tốt hơn. {@code asCurrent}: tới lúc này
     * vẫn đúng thứ tự phải tránh. */
    private record Key(int places, int kept, int anchors, int end, UUID from, int travelled, boolean afterAnchor,
                       boolean asCurrent) {
    }

    private static final class Search {
        private final Day day;
        private final DayAnchors anchors;
        private final List<Activity> kept;
        private final Map<UUID, DaySlot> slots;
        private final Predicate<UUID> isEveningPlace;
        private final OptionPace pace;
        private final int bufferMins;
        /** Giờ xong muộn nhất của {@code k} nơi giữ lại đầu tiên; -1 khi trong đó không có nơi tham quan nào. */
        private final int[] keptPlacesEnd;

        Search(Day day, DayAnchors anchors, List<Activity> kept, Map<UUID, DaySlot> slots,
               Predicate<UUID> isEveningPlace, OptionPace pace, int bufferMins) {
            this.day = day;
            this.anchors = anchors;
            this.kept = kept;
            this.slots = slots;
            this.isEveningPlace = isEveningPlace;
            this.pace = pace;
            this.bufferMins = bufferMins;
            this.keptPlacesEnd = new int[kept.size() + 1];
            keptPlacesEnd[0] = -1;
            for (int k = 0; k < kept.size(); k++) {
                keptPlacesEnd[k + 1] = OptionPace.isPlace(kept.get(k))
                        ? Math.max(keptPlacesEnd[k], minutes(kept.get(k).endTime())) : keptPlacesEnd[k];
            }
        }

        Result result(Solution solution, Outcome outcome) {
            List<Activity> acts = new ArrayList<>();
            List<PlacedAnchor> placed = new ArrayList<>();
            for (Step s : solution.last().chain()) {
                if (s.anchor() != null) {
                    placed.add(new PlacedAnchor(s.anchor().kind(), time(s.start()),
                            time(s.start() + s.anchor().minutes())));
                } else if (s.activity().isRetained()) {
                    acts.add(s.activity());
                } else {
                    Activity a = s.activity();
                    acts.add(new Activity(a.id(), a.date(), time(s.start()), time(s.start() + length(a)), a.place()));
                }
            }
            return new Result(new Day(day.date(), day.dayIndex(), day.destinationId(), DayAnchors.sorted(acts),
                    day.intercityLeg()), outcome, placed);
        }

        /** Mức bỏ quãng đầu tiên, từ {@code level}, xếp được {@code places} theo đúng {@code order}. */
        Solution solve(List<Activity> places, List<Activity> order, int level, LegTimes legs) {
            for (int i = level; i < DROPPED.size(); i++) {
                Solution s = isRepeatedLevel(i, level) ? null : at(i, places, order, null, legs);
                if (s != null) {
                    return s;
                }
            }
            return null;
        }

        /** Thứ tự khác có điểm thấp nhất theo thời gian đi ước lượng; {@code null} khi không có. */
        Solution bestOtherOrder(List<Activity> places, List<Activity> current, LegTimes estimate) {
            List<List<Activity>> orders = new ArrayList<>();
            permute(places, new ArrayList<>(), orders);
            for (int level = 0; level < DROPPED.size(); level++) {
                if (isRepeatedLevel(level, 0)) {
                    continue;
                }
                Solution best = null;
                for (List<Activity> order : orders) {
                    if (kept.isEmpty() && order.equals(places)) {
                        continue;
                    }
                    Solution s = at(level, order, null, current, estimate);
                    if (s != null && s.isBetterThan(best)) {
                        best = s;
                    }
                }
                if (best != null) {
                    return best;
                }
            }
            return null;
        }

        private static void permute(List<Activity> places, List<Activity> chosen, List<List<Activity>> out) {
            if (chosen.size() == places.size()) {
                out.add(List.copyOf(chosen));
                return;
            }
            for (Activity a : places) {
                if (!chosen.contains(a)) {
                    chosen.add(a);
                    permute(places, chosen, out);
                    chosen.remove(chosen.size() - 1);
                }
            }
        }

        /** Mức này không bỏ thêm quãng nào của ngày so với mức trước. */
        private boolean isRepeatedLevel(int level, int first) {
            return level > first && remaining(level).equals(remaining(level - 1));
        }

        private List<Anchor> remaining(int level) {
            return anchors.anchors().stream().filter(a -> !DROPPED.get(level).contains(a.kind())).toList();
        }

        /** Thử nhanh bằng giờ sớm nhất trước, xếp được mới tìm cách tốt nhất. */
        private Solution at(int level, List<Activity> places, List<Activity> order, List<Activity> avoided,
                            LegTimes legs) {
            List<Anchor> reserved = remaining(level);
            if (run(reserved, places, order, avoided, legs, true) == null) {
                return null;
            }
            return new Solution(level, run(reserved, places, order, avoided, legs, false), places);
        }

        /**
         * @param order         thứ tự bắt buộc của mọi hoạt động; {@code null} ⇒ nơi giữ lại xen vào đâu cũng được
         * @param avoided       thứ tự không được trả về; {@code null} ⇒ không tránh
         * @param earliestOnly  mỗi mục chỉ thử giờ sớm nhất: đủ để biết có xếp được không, vì xong sớm hơn không bao giờ
         *                      làm mất chỗ của mục sau
         */
        private Step run(List<Anchor> reserved, List<Activity> places, List<Activity> order, List<Activity> avoided,
                         LegTimes legs, boolean earliestOnly) {
            Map<Key, Step> layer = new LinkedHashMap<>();
            layer.put(new Key(0, 0, 0, anchors.start(), null, 0, false, avoided != null),
                    new Step(null, null, null, anchors.start(), anchors.start(), null, 0, 0));
            int all = (1 << reserved.size()) - 1;
            for (int n = places.size() + kept.size() + reserved.size(); n > 0; n--) {
                Map<Key, Step> next = new LinkedHashMap<>();
                layer.forEach((k, step) -> {
                    boolean first = step.before() == null;
                    for (int i = 0; i < reserved.size(); i++) {
                        if ((k.anchors() >> i & 1) == 0) {
                            placeAnchor(next, k, step, first, reserved.get(i), i, earliestOnly);
                        }
                    }
                    if (k.places() < places.size()
                            && isNext(order, k, places.get(k.places()))) {
                        placeActivity(next, k, step, first, places, avoided, legs, earliestOnly);
                    }
                    if (k.kept() < kept.size() && isNext(order, k, kept.get(k.kept()))) {
                        placeRetained(next, k, step, first, places.size(), avoided, legs);
                    }
                });
                layer = next;
            }
            return best(layer, places.size(), all);
        }

        private static boolean isNext(List<Activity> order, Key k, Activity a) {
            return order == null || order.get(k.places() + k.kept()).id().equals(a.id());
        }

        private static boolean isStillCurrent(List<Activity> avoided, Key k, Activity a) {
            return k.asCurrent() && avoided.get(k.places() + k.kept()).id().equals(a.id());
        }

        private static Step best(Map<Key, Step> layer, int places, int allAnchors) {
            Step best = null;
            for (Map.Entry<Key, Step> e : layer.entrySet()) {
                if (!e.getKey().asCurrent() && e.getKey().places() == places && e.getKey().anchors() == allAnchors
                        && (best == null || e.getValue().compareTo(best) < 0)) {
                    best = e.getValue();
                }
            }
            return best;
        }

        private void placeAnchor(Map<Key, Step> next, Key k, Step step, boolean first, Anchor a, int index,
                                 boolean earliestOnly) {
            int travel = first ? 0 : bufferMins;
            int ready = Math.max(anchors.start(), step.end() + travel);
            int latest = Math.min(minutes(a.to()), beforeKept(k)) - a.minutes();
            int travelled = step.from() == null ? 0 : step.travelled() + travel;
            for (int s = ceil(Math.max(ready, minutes(a.from())), DayAnchors.GRID_MINUTES); s <= latest;
                 s += DayAnchors.GRID_MINUTES) {
                int end = s + a.minutes();
                keep(next, new Key(k.places(), k.kept(), k.anchors() | 1 << index, end, k.from(), travelled, true,
                                k.asCurrent()),
                        new Step(step, null, a, s, end, step.from(), travelled,
                                step.penalty() + moving(first, s - ready, travel)));
                if (earliestOnly) {
                    return;
                }
            }
        }

        private void placeActivity(Map<Key, Step> next, Key k, Step step, boolean first, List<Activity> places,
                                   List<Activity> avoided, LegTimes legs, boolean earliestOnly) {
            Activity a = places.get(k.places());
            int travel = travelTo(k, step, first, a, legs);
            int ready = Math.max(anchors.start(), step.end() + travel);
            int length = length(a);
            int latest = Math.min(anchors.end(), beforeKept(k)) - length;
            for (int s = ceil(ready, DayAnchors.GRID_MINUTES); s <= latest; s += DayAnchors.GRID_MINUTES) {
                int end = s + length;
                if (!isAllowed(a, s, end)) {
                    continue;
                }
                long penalty = step.penalty() + moving(first, s - ready, travel)
                        + (end > NIGHT_FROM && !isEveningPlace.test(a.place().id()) ? NIGHT : 0)
                        + edges(k.places() == 0 && keptPlacesEnd[k.kept()] < 0,
                        k.places() + 1 == places.size() && !hasPlace(k.kept()), s,
                        Math.max(end, keptPlacesEnd[k.kept()]));
                keep(next, new Key(k.places() + 1, k.kept(), k.anchors(), end, a.id(), 0, false,
                                isStillCurrent(avoided, k, a)),
                        new Step(step, a, null, s, end, a, 0, penalty));
                if (earliestOnly) {
                    return;
                }
            }
        }

        private void placeRetained(Map<Key, Step> next, Key k, Step step, boolean first, int places,
                                   List<Activity> avoided, LegTimes legs) {
            Activity a = kept.get(k.kept());
            int start = minutes(a.startTime());
            // Giờ giữa hai hoạt động giữ lại liền nhau do người dùng quyết, không xét chỗ cho thời gian đi.
            boolean bothKept = !k.afterAnchor() && step.from() != null && step.from().isRetained();
            int travel = travelTo(k, step, first, a, legs);
            if (!first && !bothKept && step.end() + travel > start) {
                return;
            }
            boolean last = OptionPace.isPlace(a) && k.places() == places && !hasPlace(k.kept() + 1);
            long penalty = step.penalty() + moving(first, start - step.end() - travel, travel)
                    + edges(OptionPace.isPlace(a) && k.places() == 0 && keptPlacesEnd[k.kept()] < 0, last, start,
                    keptPlacesEnd[k.kept() + 1]);
            int end = first ? minutes(a.endTime()) : Math.max(step.end(), minutes(a.endTime()));
            Activity from = step.from() != null && bothKept && step.end() > minutes(a.endTime()) ? step.from() : a;
            keep(next, new Key(k.places(), k.kept() + 1, k.anchors(), end, from.id(), 0, false,
                            isStillCurrent(avoided, k, a)),
                    new Step(step, a, null, start, end, from, 0, penalty));
        }

        private int travelTo(Key k, Step step, boolean first, Activity to, LegTimes legs) {
            if (first) {
                return 0;
            }
            if (step.from() == null) {
                return bufferMins;
            }
            int direct = legOrBuffer(legs, step.from().place(), to.place(), bufferMins);
            return k.afterAnchor() ? remainingTravel(direct, step.travelled(), bufferMins) : direct;
        }

        /** Mục kế tiếp phải xong trước hoạt động giữ lại chưa đặt; đi tới đó được xét khi đặt nó. */
        private int beforeKept(Key k) {
            return k.kept() < kept.size() ? minutes(kept.get(k.kept()).startTime()) : 24 * 60;
        }

        private boolean hasPlace(int fromKept) {
            return kept.subList(fromKept, kept.size()).stream().anyMatch(OptionPace::isPlace);
        }

        private boolean isAllowed(Activity a, int start, int end) {
            if (start < minutes(TripFrame.DAY_START) || end > minutes(TripFrame.latestVisitEnd(pace, a.place(),
                    isEveningPlace.test(a.place().id())))) {
                return false;
            }
            DaySlot slot = slots.getOrDefault(a.id(), DaySlot.MORNING);
            if (slot.earliestStart() != null && start < minutes(slot.earliestStart())) {
                return false;
            }
            if (!a.place().isOpeningHoursKnown()) {
                return end <= (slot == DaySlot.EVENING ? Math.max(UNKNOWN_HOURS_END, minutes(a.endTime()))
                        : UNKNOWN_HOURS_END);
            }
            return a.place().periodsOn(day.date()).stream().anyMatch(p -> p.covers(time(start), time(end)));
        }

        private static long moving(boolean first, int wait, int travel) {
            if (first) {
                return 0;
            }
            return (long) TRAVEL_PER_MINUTE * travel
                    + (long) WAIT_PER_MINUTE * Math.max(0, wait - FREE_WAIT_MINUTES)
                    + (wait >= LONG_WAIT_MINUTES ? LONG_WAIT : 0);
        }

        private long edges(boolean firstPlace, boolean lastPlace, int start, int end) {
            return (firstPlace ? (long) LATE_START_PER_MINUTE * Math.max(0, start - LATE_START) : 0)
                    + (lastPlace ? (long) EARLY_END_PER_MINUTE
                    * Math.max(0, Math.min(EARLY_END, anchors.end() - BEFORE_DAY_END) - end) : 0);
        }

        private static int length(Activity a) {
            return minutes(a.endTime()) - minutes(a.startTime());
        }

        private static void keep(Map<Key, Step> next, Key key, Step step) {
            next.merge(key, step, (a, b) -> b.compareTo(a) < 0 ? b : a);
        }
    }
}
