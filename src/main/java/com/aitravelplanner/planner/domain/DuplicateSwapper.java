package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.DayOrderOptimizer.Point;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;

import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Thay địa điểm lặp trong một phương án, rồi địa điểm chung của cặp phương án dùng lại quá nửa (TASK-144, AC-BE-23.13,
 * AC-BE-23.15). Thay tại chỗ: không dời, không bỏ hoạt động khác, nên số nơi và nhịp đi giữ nguyên.
 * Không có địa điểm phù hợp ⇒ giữ nguyên. Hàm thuần.
 */
public final class DuplicateSwapper {

    /** Ngày không dài thêm quá mức này, theo đường chim bay (TASK-144 §6.2). */
    static final double MAX_EXTRA_METERS = 1_000;
    /** Ngày không hết sớm hơn quá mức này. */
    static final int MAX_EARLIER_DAY_END_MINUTES = 30;
    /** Không thêm khoảng trống từ mức này: 2 giờ trống và 15 phút đi đường. */
    static final int LONG_GAP_MINUTES = GapFiller.MIN_GAP_MINUTES + 15;

    /** Địa điểm có thể thay vào một ngày của phương án {@code plan}, theo độ ưu tiên. */
    @FunctionalInterface
    public interface Pool {
        List<SchedulablePlace> of(int plan, Day day);
    }

    /** Thử một địa điểm thay cho hoạt động của ngày; xem {@link GapFiller#replace}. */
    @FunctionalInterface
    public interface Replace {
        Optional<Day> apply(Day day, Activity old, List<SchedulablePlace> pool, Predicate<Day> accept);
    }

    private record Target(int plan, Activity activity, int gain) {
    }

    private final List<ScheduledPlan> plans;
    private final Pool pool;
    private final Replace replace;
    private final Predicate<UUID> matchesInterest;
    private final Function<UUID, Point> pointOf;

    DuplicateSwapper(List<ScheduledPlan> plans, Pool pool, Replace replace, Predicate<UUID> matchesInterest,
                             Function<UUID, Point> pointOf) {
        this.plans = new ArrayList<>(plans);
        this.pool = pool;
        this.replace = replace;
        this.matchesInterest = matchesInterest;
        this.pointOf = pointOf;
    }

    /**
     * @param enoughPlaces    đủ địa điểm để làm khác (TASK-139 §6.2); không đủ ⇒ chỉ thay nơi lặp trong cùng phương án
     * @param matchesInterest nơi khớp sở thích chỉ được thay bằng nơi cũng khớp
     */
    public static List<ScheduledPlan> swap(List<ScheduledPlan> plans, boolean enoughPlaces, Pool pool, Replace replace,
                                           Predicate<UUID> matchesInterest, Function<UUID, Point> pointOf) {
        DuplicateSwapper s = new DuplicateSwapper(plans, pool, replace, matchesInterest, pointOf);
        for (int i = 0; i < plans.size(); i++) {
            s.swapRepeats(i, enoughPlaces);
        }
        if (enoughPlaces) {
            s.swapShared();
        }
        return List.copyOf(s.plans);
    }

    private void swapRepeats(int i, boolean enoughPlaces) {
        Set<UUID> seen = new HashSet<>();
        for (Activity a : activities(plans.get(i))) {
            if (seen.add(a.place().id()) || !swappable(a)) {
                continue;
            }
            Set<UUID> own = chosen(i);
            tryReplace(i, a, p -> enoughPlaces && others(i).stream()
                    .anyMatch(o -> OptionDiversity.wouldReuseMoreThanHalf(own, o, p)));
        }
    }

    private void swapShared() {
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Target t : targets()) {
                if (tryReplace(t.plan(), t.activity(), p -> others(t.plan()).stream().anyMatch(o -> o.contains(p)))) {
                    changed = true; // tính lại các cặp sau mỗi lần thay, để chỉ thay đủ số cần
                    break;
                }
            }
        }
    }

    /**
     * Nơi chung của các cặp còn trùng quá nửa. Thay trước: nơi gỡ được nhiều cặp hơn, nơi không khớp sở thích, phương án
     * nhiều nơi hơn, rồi theo giờ (TASK-144 §6.1).
     */
    private List<Target> targets() {
        List<Set<UUID>> sets = new ArrayList<>();
        for (int i = 0; i < plans.size(); i++) {
            sets.add(chosen(i));
        }
        List<Target> out = new ArrayList<>();
        for (int i = 0; i < plans.size(); i++) {
            Map<UUID, Long> count = new HashMap<>();
            activities(plans.get(i)).forEach(a -> count.merge(a.place().id(), 1L, Long::sum));
            for (Activity a : activities(plans.get(i))) {
                int gain = 0;
                for (int j = 0; j < plans.size(); j++) {
                    if (j != i && sets.get(j).contains(a.place().id())
                            && OptionDiversity.reusingPairs(List.of(sets.get(i), sets.get(j))) > 0) {
                        gain++;
                    }
                }
                if (gain > 0 && swappable(a) && count.get(a.place().id()) == 1) {
                    out.add(new Target(i, a, gain));
                }
            }
        }
        out.sort(Comparator.comparingInt((Target t) -> -t.gain())
                .thenComparing(t -> matchesInterest.test(t.activity().place().id()))
                .thenComparingInt(t -> -sets.get(t.plan()).size())
                .thenComparing(t -> t.activity().date()).thenComparing(t -> t.activity().startTime()));
        return out;
    }

    ScheduledPlan plan(int i) {
        return plans.get(i);
    }

    /** Thay {@code old} của phương án {@code i} bằng nơi vừa chỗ đầu tiên không bị {@code blocked}; {@code false} ⇒ giữ nguyên. */
    boolean tryReplace(int i, Activity old, Predicate<UUID> blocked) {
        ScheduledPlan plan = plans.get(i);
        Day day = plan.days().stream().filter(d -> d.activities().contains(old)).findFirst().orElseThrow();
        Set<UUID> own = activities(plan).stream().map(a -> a.place().id())
                .collect(Collectors.toCollection(HashSet::new));
        plan.unscheduledSuggestions().forEach(s -> own.add(s.place().id())); // không vừa có giờ vừa là gợi ý chưa xếp
        boolean needsInterest = matchesInterest.test(old.place().id());
        double maxMeters = meters(day, null, null) + MAX_EXTRA_METERS;
        // Quãng đường không phụ thuộc giờ bắt đầu ⇒ loại nơi quá xa ở đây, trước khi Replace hỏi tuyến.
        List<SchedulablePlace> usable = pool.of(i, day).stream().filter(p -> !own.contains(p.id())
                && !blocked.test(p.id()) && (!needsInterest || matchesInterest.test(p.id()))
                && meters(day, old, p.id()) <= maxMeters).toList();
        Day changed = replace.apply(day, old, usable, d -> noWorse(day, d)).orElse(null);
        if (changed == null) {
            return false;
        }
        List<Day> days = new ArrayList<>(plan.days());
        days.set(days.indexOf(day), changed);
        plans.set(i, new ScheduledPlan(days, plan.unscheduledSuggestions(), plan.dropped()));
        return true;
    }

    private boolean noWorse(Day before, Day after) {
        return Duration.between(end(after), end(before)).toMinutes() <= MAX_EARLIER_DAY_END_MINUTES
                && longGaps(after) <= longGaps(before);
    }

    /** Quãng đường chim bay của ngày khi {@code old} ({@code null} ⇒ không thay) đổi thành {@code replacement}. */
    private double meters(Day day, Activity old, UUID replacement) {
        return DayOrderOptimizer.pathMeters(sorted(day).stream()
                .map(a -> pointOf.apply(a.equals(old) ? replacement : a.place().id()))
                .filter(Objects::nonNull).toList());
    }

    private static LocalTime end(Day day) {
        return day.activities().stream().map(Activity::endTime).max(Comparator.naturalOrder()).orElseThrow();
    }

    private static long longGaps(Day day) {
        List<Activity> acts = sorted(day);
        long gaps = 0;
        for (int k = 1; k < acts.size(); k++) {
            if (Duration.between(acts.get(k - 1).endTime(), acts.get(k).startTime()).toMinutes()
                    >= LONG_GAP_MINUTES) {
                gaps++;
            }
        }
        return gaps;
    }

    static boolean swappable(Activity a) {
        return !a.isRetained() && OptionPace.isPlace(a);
    }

    Set<UUID> chosen(int i) {
        return activities(plans.get(i)).stream().filter(DuplicateSwapper::swappable).map(a -> a.place().id())
                .collect(Collectors.toSet());
    }

    List<Set<UUID>> others(int i) {
        List<Set<UUID>> out = new ArrayList<>();
        for (int j = 0; j < plans.size(); j++) {
            if (j != i) {
                out.add(chosen(j));
            }
        }
        return out;
    }

    static List<Activity> activities(ScheduledPlan plan) {
        return plan.days().stream().flatMap(d -> sorted(d).stream()).toList();
    }

    private static List<Activity> sorted(Day day) {
        return day.activities().stream().sorted(Comparator.comparing(Activity::startTime)
                .thenComparing(Activity::endTime)).toList();
    }
}
