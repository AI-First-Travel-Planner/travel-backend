package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.DayOrderOptimizer.Point;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * Chia các phương án thành ba nhịp đi (TASK-138, FR-BE-32): dự định nhịp theo số nơi, cắt nơi vượt trần, rồi gắn nhịp
 * theo số nơi thật. Hàm thuần: không gọi AI, không tự tính giờ; xếp lại giờ của ngày bị cắt do nơi gọi truyền vào.
 */
public final class PaceSelector {

    /** Mỗi nhịp tối đa một phương án. */
    public static final int MAX_OPTIONS = OptionPace.values().length;

    private final TripFrame frame;
    private final int unknownLegBufferMins;
    private final Predicate<UUID> matchesInterest;
    private final Function<UUID, Point> pointOf;

    /**
     * @param matchesInterest địa điểm khớp ít nhất một sở thích của chuyến; chuyến không có sở thích ⇒ luôn đúng
     * @param pointOf         toạ độ địa điểm, {@code null} khi thiếu
     */
    public PaceSelector(TripFrame frame, int unknownLegBufferMins, Predicate<UUID> matchesInterest,
                        Function<UUID, Point> pointOf) {
        this.frame = Objects.requireNonNull(frame, "frame");
        this.unknownLegBufferMins = unknownLegBufferMins;
        this.matchesInterest = Objects.requireNonNull(matchesInterest, "matchesInterest");
        this.pointOf = Objects.requireNonNull(pointOf, "pointOf");
    }

    /**
     * Phương án hợp lệ chờ gắn nhịp.
     *
     * @param index      số của phương án phía nơi gọi, trả lại nguyên trong {@link Assigned}
     * @param reschedule như {@link #trim}
     */
    public record Candidate(int index, OptionPace intended, ScheduledPlan plan, UnaryOperator<Day> reschedule) {
    }

    /** @param plan lịch đã cắt theo trần của {@code pace} */
    public record Assigned(int index, OptionPace pace, ScheduledPlan plan) {
    }

    /** Nhịp dự định của từng phương án: nhiều nơi nhất ⇒ dày nhất, bằng nhau ⇒ theo thứ tự sinh (FR-T138-2). */
    public static List<OptionPace> intended(List<ScheduledPlan> plans) {
        OptionPace[] paces = OptionPace.values();
        if (plans.size() > MAX_OPTIONS) {
            throw new IllegalArgumentException("at most " + MAX_OPTIONS + " plan options");
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < plans.size(); i++) {
            order.add(i);
        }
        order.sort(Comparator.comparingInt(i -> -total(plans.get(i))));
        List<OptionPace> out = new ArrayList<>(Collections.nCopies(plans.size(), null));
        for (int k = 0; k < order.size(); k++) {
            out.set(order.get(k), paces[k]);
        }
        return List.copyOf(out);
    }

    /** Trần số nơi của từng ngày, phần tử thứ i là ngày {@code i + 1}. */
    public List<Integer> caps(ScheduledPlan plan, OptionPace pace) {
        return plan.days().stream().map(d -> pace.capOf(frame, d, unknownLegBufferMins)).toList();
    }

    /**
     * Bỏ bớt nơi ở ngày vượt trần (§6.2). Nơi bị bỏ không vào {@code unscheduledSuggestions}.
     *
     * @param reschedule xếp lại giờ một ngày đã cắt; làm mất thêm nơi khác ⇒ giữ giờ cũ của các nơi còn lại
     */
    public ScheduledPlan trim(ScheduledPlan plan, OptionPace pace, UnaryOperator<Day> reschedule) {
        List<Integer> caps = caps(plan, pace);
        List<Day> days = new ArrayList<>();
        for (int i = 0; i < plan.days().size(); i++) {
            Day day = plan.days().get(i);
            if (OptionPace.placesIn(day) > caps.get(i)) {
                Day cut = cut(day, caps.get(i));
                Day moved = reschedule.apply(cut);
                day = placeCounts(moved).equals(placeCounts(cut)) ? moved : cut;
            }
            days.add(day);
        }
        return days.equals(plan.days()) ? plan
                : new ScheduledPlan(days, plan.unscheduledSuggestions(), plan.dropped());
    }

    /**
     * Gắn nhịp (FR-T138-4): mỗi phương án nhận nhịp dày nhất không dày hơn dự định, thưa hơn mọi nhịp đã gắn và đạt mức
     * tối thiểu; không còn nhịp nào ⇒ bỏ. Có ít nhất một phương án vào thì có ít nhất một phương án ra, vì
     * {@link OptionPace#RELAXED} không có mức tối thiểu (FR-T138-5).
     *
     * @return theo thứ tự nhịp, dày trước
     */
    public List<Assigned> assign(List<Candidate> candidates) {
        List<Assigned> out = new ArrayList<>();
        int next = 0;
        for (Candidate c : candidates.stream().sorted(Comparator.comparing(Candidate::intended)).toList()) {
            for (int p = Math.max(next, c.intended().ordinal()); p < OptionPace.values().length; p++) {
                OptionPace pace = OptionPace.values()[p];
                if (reaches(c.plan(), pace)) {
                    out.add(new Assigned(c.index(), pace, trim(c.plan(), pace, c.reschedule())));
                    next = p + 1;
                    break;
                }
            }
        }
        return List.copyOf(out);
    }

    /** Mức tối thiểu §6.3, đếm số nơi còn lại sau khi cắt theo trần của {@code pace}. */
    private boolean reaches(ScheduledPlan plan, OptionPace pace) {
        if (pace == OptionPace.RELAXED) {
            return true;
        }
        List<Integer> caps = caps(plan, pace);
        int most = sum(caps);
        int sparser = sum(caps(plan, OptionPace.values()[pace.ordinal() + 1]));
        int kept = 0;
        for (int i = 0; i < caps.size(); i++) {
            kept += Math.min(caps.get(i), OptionPace.placesIn(plan.days().get(i)));
        }
        return most > sparser && kept >= OptionDiversity.minimumPlaces(most, sparser);
    }

    private Day cut(Day day, int cap) {
        List<Activity> left = new ArrayList<>(day.activities());
        left.sort(Comparator.comparing(Activity::startTime).thenComparing(Activity::endTime));
        for (int extra = OptionPace.placesIn(day) - cap; extra > 0; extra--) {
            left.remove(leastWanted(left));
        }
        return new Day(day.date(), day.dayIndex(), day.destinationId(), left, day.intercityLeg());
    }

    /**
     * Nơi bỏ trước (§6.2): không khớp sở thích, rồi làm quãng đường của ngày giảm nhiều nhất, rồi {@code id} lớn hơn.
     * Không bao giờ là hoạt động giữ lại. Trần không nhỏ hơn số nơi giữ lại nên luôn còn nơi để bỏ.
     */
    private Activity leastWanted(List<Activity> activities) {
        return activities.stream().filter(a -> OptionPace.isPlace(a) && !a.isRetained())
                .max(Comparator.comparing((Activity a) -> !matchesInterest.test(a.place().id()))
                        .thenComparingLong(a -> metersSaved(activities, a))
                        .thenComparing(a -> a.place().id()))
                .orElseThrow();
    }

    /** Làm tròn mét, để sai số của số thực không quyết khi hai nơi bằng nhau. */
    private long metersSaved(List<Activity> activities, Activity removed) {
        if (pointOf.apply(removed.place().id()) == null) {
            return 0;
        }
        List<Activity> without = new ArrayList<>(activities);
        without.remove(removed);
        return Math.round(pathMeters(activities) - pathMeters(without));
    }

    /** Nơi thiếu toạ độ bị bỏ qua: đường đi nối thẳng hai nơi có toạ độ ở hai bên. */
    private double pathMeters(List<Activity> activities) {
        return DayOrderOptimizer.pathMeters(activities.stream().map(a -> pointOf.apply(a.place().id()))
                .filter(Objects::nonNull).toList());
    }

    private static Map<UUID, Integer> placeCounts(Day day) {
        Map<UUID, Integer> out = new HashMap<>();
        day.activities().forEach(a -> out.merge(a.place().id(), 1, Integer::sum));
        return out;
    }

    private static int total(ScheduledPlan plan) {
        return plan.days().stream().mapToInt(OptionPace::placesIn).sum();
    }

    private static int sum(List<Integer> values) {
        return values.stream().mapToInt(Integer::intValue).sum();
    }
}
