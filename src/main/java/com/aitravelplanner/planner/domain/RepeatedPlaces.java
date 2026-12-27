package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * Bỏ địa điểm AI chọn lại trong cùng phương án (BUG-012). Giữ lần đầu xếp được giờ; lần lặp ở ngày sau hoặc cùng ngày
 * được thay tại chỗ bằng địa điểm dự phòng AI đề xuất, hết thì địa điểm trong danh mục (TASK-105), nếu xếp vừa mà không
 * làm mất hoạt động khác; không thì bỏ. Ngày sẽ không còn hoạt động nào thì giữ nguyên. Chỉ chọn địa điểm được đưa vào,
 * giờ do bộ xếp giờ quyết.
 */
public final class RepeatedPlaces {

    private final List<DaySelection> days;
    private final List<List<SchedulablePlace>> extras;
    private final List<List<SchedulablePlace>> catalog;
    private final Set<UUID> own;
    private final List<Set<UUID>> others;
    private final UnaryOperator<List<DaySelection>> order;
    private final Function<List<DaySelection>, ScheduledPlan> estimate;
    private final Function<List<DaySelection>, ScheduledPlan> schedule;
    private final List<UUID> replacements = new ArrayList<>();

    /** @param replacements id địa điểm đã thay vào, theo thứ tự ngày */
    public record Result(List<DaySelection> days, List<UUID> replacements) {

        public Result {
            days = List.copyOf(days);
            replacements = List.copyOf(replacements);
        }
    }

    private RepeatedPlaces(List<DaySelection> days, List<List<SchedulablePlace>> extras,
                           List<List<SchedulablePlace>> catalog, Set<UUID> own, List<Set<UUID>> others,
                           UnaryOperator<List<DaySelection>> order,
                           Function<List<DaySelection>, ScheduledPlan> estimate,
                           Function<List<DaySelection>, ScheduledPlan> schedule) {
        this.days = new ArrayList<>(days);
        this.extras = extras;
        this.catalog = catalog;
        this.own = new HashSet<>(own);
        this.others = others;
        this.order = order;
        this.estimate = estimate;
        this.schedule = schedule;
    }

    /**
     * @param extras   địa điểm dự phòng theo ngày, phần tử thứ i là ngày {@code i + 1}, theo độ ưu tiên
     * @param catalog  địa điểm trong danh mục theo ngày, dùng sau {@code extras}
     * @param own      mọi địa điểm đã chọn của phương án này
     * @param others   bộ địa điểm của từng phương án còn lại, để không dùng lại quá nửa; rỗng khi không đủ địa điểm để
     *                 làm khác (TASK-139 FR-T139-6)
     * @param order    sắp thứ tự trong buổi như phương án thật (TASK-040); các ngày độc lập
     * @param estimate xếp giờ với cận dưới thời gian chặng, không gọi tuyến: chỉ để loại sớm địa điểm thay
     * @param schedule xếp giờ như phương án thật, có tuyến; các ngày xếp độc lập
     * @return rỗng khi không có gì để đổi
     */
    public static Optional<Result> drop(List<DaySelection> days, List<List<SchedulablePlace>> extras,
                                        List<List<SchedulablePlace>> catalog, Set<UUID> own,
                                        List<Set<UUID>> others,
                                        UnaryOperator<List<DaySelection>> order,
                                        Function<List<DaySelection>, ScheduledPlan> estimate,
                                        Function<List<DaySelection>, ScheduledPlan> schedule) {
        List<UUID> chosen = days.stream().flatMap(d -> d.places().stream()).map(SchedulablePlace::id).toList();
        if (new HashSet<>(chosen).size() == chosen.size()) {
            return Optional.empty();
        }
        return new RepeatedPlaces(days, extras, catalog, own, others, order, estimate, schedule).run();
    }

    private Optional<Result> run() {
        List<DaySelection> before = List.copyOf(days);
        Set<UUID> used = new HashSet<>();
        for (int i = 0; i < days.size(); i++) {
            List<Integer> repeats = repeats(days.get(i), used);
            if (!repeats.isEmpty()) {
                dropFromDay(i, repeats);
            }
            chosenActivities(i).forEach(a -> used.add(a.place().id()));
        }
        return days.equals(before) ? Optional.empty() : Optional.of(new Result(days, replacements));
    }

    /** Vị trí các địa điểm đã xếp ở ngày trước, hoặc đã có trước đó trong ngày. */
    private static List<Integer> repeats(DaySelection day, Set<UUID> used) {
        List<Integer> out = new ArrayList<>();
        Set<UUID> inDay = new HashSet<>();
        for (int k = 0; k < day.places().size(); k++) {
            UUID id = day.places().get(k).id();
            if (used.contains(id) || !inDay.add(id)) {
                out.add(k);
            }
        }
        return out;
    }

    private void dropFromDay(int i, List<Integer> repeats) {
        DaySelection original = days.get(i);
        boolean hadActivities = !allActivities(i).isEmpty();
        List<SchedulablePlace> places = new ArrayList<>();
        List<DaySlot> slots = new ArrayList<>();
        for (int k = 0; k < original.places().size(); k++) {
            if (!repeats.contains(k)) {
                places.add(original.places().get(k));
                slots.add(original.slots().get(k));
            }
        }
        days.set(i, with(original, places, slots));
        int inserted = 0;
        for (int r = 0; r < repeats.size(); r++) {
            // Trước vị trí này đã bỏ r lần lặp, thay được `inserted` lần.
            int position = repeats.get(r) - r + inserted;
            if (replace(i, position, original.slots().get(repeats.get(r)))) {
                inserted++;
            }
        }
        if (hadActivities && allActivities(i).isEmpty()) {
            days.set(i, original);
        }
    }

    /**
     * Thử lần lượt địa điểm dự phòng; nhận khi trên lịch có tuyến thật nó được xếp giờ và mọi hoạt động đang có của ngày
     * vẫn còn.
     */
    private boolean replace(int i, int position, DaySlot slot) {
        DaySelection current = days.get(i);
        Set<UUID> keep = placeIds(allActivities(i));
        for (SchedulablePlace extra : pool(i)) {
            if (own.contains(extra.id()) || extra.visitMinutes() == null
                    || others.stream().anyMatch(o -> OptionDiversity.wouldReuseMoreThanHalf(own, o, extra.id()))) {
                continue;
            }
            List<SchedulablePlace> places = new ArrayList<>(current.places());
            List<DaySlot> slots = new ArrayList<>(current.slots());
            places.add(position, extra);
            slots.add(position, slot);
            days.set(i, with(current, places, slots));
            Set<UUID> needed = new HashSet<>(keep);
            needed.add(extra.id());
            if (mayFit(i, needed) && placeIds(allActivities(i)).containsAll(needed)) {
                own.add(extra.id());
                replacements.add(extra.id());
                return true;
            }
            days.set(i, current);
        }
        return false;
    }

    /**
     * Loại sớm, không gọi tuyến: chỉ xếp các địa điểm cần có, theo đúng thứ tự của lịch thật, với cận dưới thời gian
     * chặng. Không đủ chỗ ở đây thì lịch có tuyến thật cũng không đủ, nên không loại nhầm địa điểm vừa.
     */
    private boolean mayFit(int i, Set<UUID> needed) {
        List<DaySelection> trial = new ArrayList<>(order.apply(days));
        DaySelection day = trial.get(i);
        List<SchedulablePlace> places = new ArrayList<>();
        List<DaySlot> slots = new ArrayList<>();
        for (int k = 0; k < day.places().size(); k++) {
            if (needed.contains(day.places().get(k).id())) {
                places.add(day.places().get(k));
                slots.add(day.slots().get(k));
            }
        }
        trial.set(i, with(day, places, slots));
        return placeIds(estimate.apply(trial).days().get(i).activities()).containsAll(needed);
    }

    /** Dự phòng của chính ngày đó, rồi của ngày khác cùng điểm đến theo thứ tự ngày (như TASK-104), rồi danh mục. */
    private List<SchedulablePlace> pool(int i) {
        List<SchedulablePlace> out = new ArrayList<>(extras.get(i));
        for (int j = 0; j < days.size(); j++) {
            if (j != i && days.get(j).destinationId().equals(days.get(i).destinationId())) {
                out.addAll(extras.get(j));
            }
        }
        out.addAll(catalog.get(i));
        return out;
    }

    private static Set<UUID> placeIds(List<Activity> activities) {
        return activities.stream().map(a -> a.place().id()).collect(Collectors.toSet());
    }

    private List<Activity> allActivities(int i) {
        return schedule.apply(order.apply(days)).days().get(i).activities();
    }

    private List<Activity> chosenActivities(int i) {
        return allActivities(i).stream().filter(a -> !a.isRetained()).toList();
    }

    private static DaySelection with(DaySelection day, List<SchedulablePlace> places, List<DaySlot> slots) {
        return new DaySelection(day.destinationId(), places, day.legMinutesBefore(), day.intercityLeg(), slots);
    }
}
