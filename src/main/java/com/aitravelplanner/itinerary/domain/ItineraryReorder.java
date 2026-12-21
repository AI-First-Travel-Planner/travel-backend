package com.aitravelplanner.itinerary.domain;

import com.aitravelplanner.itinerary.domain.ActivityWarnings.Slot;
import com.aitravelplanner.itinerary.domain.ActivityWarnings.Type;
import com.aitravelplanner.itinerary.domain.ActivityWarnings.Warning;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.domain.DayOrderOptimizer;
import com.aitravelplanner.planner.domain.DayOrderOptimizer.Point;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Đề xuất sắp lại thứ tự hoạt động trong từng ngày cho bớt thời gian đi đường ({@code itinerary-api.md} §2.10,
 * TASK-071). Hàm thuần: thời gian chặng mới do người gọi cấp qua {@link LegMinutes}; không ghi gì.
 *
 * <p>Hoạt động được giữ (cố định hoặc đã sửa tay) chia ngày thành các đoạn; mỗi đoạn sắp riêng bằng
 * {@link DayOrderOptimizer}, giữ thời lượng từng hoạt động và khoảng chờ ở từng vị trí. Đoạn chỉ đổi khi thời gian
 * đi đường giảm hẳn và không sinh cảnh báo mới (FR-T071-3 → FR-T071-5).
 */
public final class ItineraryReorder {

    /** Giờ kết thúc khung ngày mặc định (AC-F14.7). */
    static final int DAY_END_MINUTE = 21 * 60;
    private static final int MINUTES_PER_DAY = 24 * 60;
    private static final Set<Type> GUARDED = EnumSet.of(Type.TIME_OVERLAP, Type.OUTSIDE_OPENING_HOURS);

    private ItineraryReorder() {
    }

    public enum DayStatus {
        CHANGED("changed"), UNCHANGED("unchanged"), SKIPPED("skipped");

        private final String value;

        DayStatus(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public enum SkipReason {
        NOT_UPCOMING("not_upcoming"), INTERCITY_TRAVEL_DAY("intercity_travel_day"),
        ROUTE_DATA_MISSING("route_data_missing");

        private final String value;

        SkipReason(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public enum Outcome {
        IMPROVED("improved"), NO_IMPROVEMENT("no_improvement"), INSUFFICIENT_DATA("insufficient_data"),
        NO_DAYS_LEFT("no_days_left");

        private final String value;

        Outcome(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    /** Phút chặng nội thành giữa hai địa điểm; {@code null} ⇒ chưa xác định. */
    @FunctionalInterface
    public interface LegMinutes {
        Integer minutes(Place from, Place to);
    }

    /** Một hoạt động của ngày; {@code held} ⇒ cố định hoặc đã sửa tay, giữ ngày, giờ, vị trí. */
    public record Stop(UUID activityId, LocalTime start, LocalTime end, Place place, boolean held) {

        public Stop {
            Objects.requireNonNull(activityId, "activityId");
            Objects.requireNonNull(start, "start");
            Objects.requireNonNull(end, "end");
            Objects.requireNonNull(place, "place");
        }
    }

    /** Chặng nội thành đang lưu; {@code minutes = null} ⇒ chưa xác định. */
    public record StoredLeg(UUID fromActivityId, UUID toActivityId, Integer minutes) {
    }

    public record DayInput(LocalDate date, int dayIndex, boolean intercityTravelDay, List<Stop> stops,
                           List<StoredLeg> legs) {

        public DayInput {
            Objects.requireNonNull(date, "date");
            stops = List.copyOf(stops);
            legs = List.copyOf(legs);
        }
    }

    public record Minutes(int before, int after) {
    }

    /** Hoạt động theo giờ mới; {@code previousStart} là giờ bắt đầu trong lịch hiện tại. */
    public record Placed(UUID activityId, LocalTime start, LocalTime end, LocalTime previousStart, boolean held) {
    }

    /** {@code activities} chỉ có khi {@link DayStatus#CHANGED}; {@code travelMinutes} {@code null} khi bỏ qua. */
    public record DayResult(LocalDate date, int dayIndex, DayStatus status, SkipReason skipReason,
                            Minutes travelMinutes, List<Placed> activities) {

        public DayResult {
            activities = List.copyOf(activities);
        }
    }

    public record Result(Outcome outcome, Minutes travelMinutes, List<DayResult> days) {

        public Result {
            days = List.copyOf(days);
        }
    }

    /**
     * @param days  mọi ngày của lịch trình theo {@code dayIndex}
     * @param today hôm nay theo múi giờ của lịch trình; ngày không sau hôm nay bị bỏ qua
     */
    public static Result optimize(List<DayInput> days, LocalDate today, LegMinutes legs) {
        Objects.requireNonNull(today, "today");
        Objects.requireNonNull(legs, "legs");
        List<DayResult> out = days.stream().map(d -> day(d, today, legs)).toList();
        int considered = 0;
        int missing = 0;
        boolean changed = false;
        int before = 0;
        int after = 0;
        for (DayResult d : out) {
            if (d.skipReason() == SkipReason.NOT_UPCOMING || d.skipReason() == SkipReason.INTERCITY_TRAVEL_DAY) {
                continue;
            }
            considered++;
            if (d.skipReason() == SkipReason.ROUTE_DATA_MISSING) {
                missing++;
                continue;
            }
            changed |= d.status() == DayStatus.CHANGED;
            before += d.travelMinutes().before();
            after += d.travelMinutes().after();
        }
        Outcome outcome = considered == 0 ? Outcome.NO_DAYS_LEFT
                : missing == considered ? Outcome.INSUFFICIENT_DATA
                : changed ? Outcome.IMPROVED : Outcome.NO_IMPROVEMENT;
        Minutes total = considered > missing ? new Minutes(before, after) : null;
        return new Result(outcome, total, out);
    }

    private static DayResult skipped(DayInput d, SkipReason reason) {
        return new DayResult(d.date(), d.dayIndex(), DayStatus.SKIPPED, reason, null, List.of());
    }

    private static DayResult day(DayInput d, LocalDate today, LegMinutes legs) {
        if (!d.date().isAfter(today)) {
            return skipped(d, SkipReason.NOT_UPCOMING);
        }
        if (d.intercityTravelDay()) {
            return skipped(d, SkipReason.INTERCITY_TRAVEL_DAY);
        }
        List<Stop> stops = d.stops().stream()
                .sorted(Comparator.comparing(Stop::start).thenComparing(Stop::end))
                .toList();
        Map<List<UUID>, Integer> stored = new HashMap<>();
        d.legs().forEach(l -> {
            if (l.minutes() != null) {
                stored.put(List.of(l.fromActivityId(), l.toActivityId()), l.minutes());
            }
        });
        if (stops.stream().anyMatch(s -> s.place().coordinates() == null)) {
            return skipped(d, SkipReason.ROUTE_DATA_MISSING);
        }
        int before = 0;
        for (int k = 1; k < stops.size(); k++) {
            Integer m = stored.get(pair(stops.get(k - 1), stops.get(k)));
            if (m == null) {
                return skipped(d, SkipReason.ROUTE_DATA_MISSING);
            }
            before += m;
        }

        Day day = new Day(d.date(), stops, stored, legs);
        int saved = day.reorderSegments();
        if (saved == 0) {
            return new DayResult(d.date(), d.dayIndex(), DayStatus.UNCHANGED, null, new Minutes(before, before),
                    List.of());
        }
        return new DayResult(d.date(), d.dayIndex(), DayStatus.CHANGED, null, new Minutes(before, before - saved),
                day.placed());
    }

    private static List<UUID> pair(Stop a, Stop b) {
        return List.of(a.activityId(), b.activityId());
    }

    private static int minuteOf(LocalTime t) {
        return t.getHour() * 60 + t.getMinute();
    }

    private static Point point(Place p) {
        return new Point(p.coordinates().lat().doubleValue(), p.coordinates().lng().doubleValue());
    }

    /** Trạng thái đang sắp của một ngày: thứ tự và giờ (phút trong ngày) hiện tại. */
    private static final class Day {

        private final LocalDate date;
        private final List<Stop> original;
        private final Map<List<UUID>, Integer> stored;
        private final LegMinutes legs;
        private final List<Stop> order;
        private final int[] start;
        private final int[] end;
        private final int latestEnd;
        private final Map<UUID, Set<Type>> originalWarnings;

        Day(LocalDate date, List<Stop> stops, Map<List<UUID>, Integer> stored, LegMinutes legs) {
            this.date = date;
            this.original = stops;
            this.stored = stored;
            this.legs = legs;
            this.order = new ArrayList<>(stops);
            this.start = new int[stops.size()];
            this.end = new int[stops.size()];
            int latest = 0;
            for (int i = 0; i < stops.size(); i++) {
                start[i] = minuteOf(stops.get(i).start());
                end[i] = minuteOf(stops.get(i).end());
                latest = Math.max(latest, end[i]);
            }
            this.latestEnd = latest;
            this.originalWarnings = guardedWarnings(order, start, end);
        }

        /** @return số phút đi đường bớt được (0 ⇒ không đổi gì) */
        int reorderSegments() {
            int saved = 0;
            int i = 0;
            while (i < original.size()) {
                if (original.get(i).held()) {
                    i++;
                    continue;
                }
                int j = i;
                while (j + 1 < original.size() && !original.get(j + 1).held()) {
                    j++;
                }
                saved += reorder(i, j);
                i = j + 1;
            }
            return saved;
        }

        /** Sắp đoạn {@code [from, to]} (chỉ số trong lịch cũ); trả số phút bớt được, 0 khi giữ đoạn cũ. */
        private int reorder(int from, int to) {
            Stop prev = from > 0 ? original.get(from - 1) : null;
            Stop next = to + 1 < original.size() ? original.get(to + 1) : null;
            List<Stop> segment = original.subList(from, to + 1);
            List<Point> points = segment.stream().map(s -> point(s.place())).toList();
            List<Integer> idx = DayOrderOptimizer.order(points, prev == null ? null : point(prev.place()));
            List<Stop> candidate = idx.stream().map(segment::get).toList();
            if (candidate.equals(segment)) {
                return 0;
            }

            int oldMinutes = 0;
            int[] waits = new int[segment.size()];
            for (int k = 0; k < segment.size(); k++) {
                Stop before = k == 0 ? prev : segment.get(k - 1);
                if (before == null) {
                    continue;
                }
                int leg = stored.get(pair(before, segment.get(k)));
                oldMinutes += leg;
                int beforeEnd = k == 0 ? minuteOf(prev.end()) : minuteOf(before.end());
                waits[k] = Math.max(0, minuteOf(segment.get(k).start()) - beforeEnd - leg);
            }
            if (next != null) {
                oldMinutes += stored.get(pair(segment.get(segment.size() - 1), next));
            }

            int newMinutes = 0;
            int[] newStart = new int[candidate.size()];
            int[] newEnd = new int[candidate.size()];
            for (int k = 0; k < candidate.size(); k++) {
                Stop s = candidate.get(k);
                int duration = minuteOf(s.end()) - minuteOf(s.start());
                Stop before = k == 0 ? prev : candidate.get(k - 1);
                if (before == null) {
                    newStart[k] = minuteOf(segment.get(0).start());
                } else {
                    Integer leg = legMinutes(before, s);
                    if (leg == null) {
                        return 0;
                    }
                    newMinutes += leg;
                    int beforeEnd = k == 0 ? minuteOf(prev.end()) : newEnd[k - 1];
                    newStart[k] = beforeEnd + waits[k] + leg;
                }
                newEnd[k] = newStart[k] + duration;
                if (newEnd[k] >= MINUTES_PER_DAY) {
                    return 0;
                }
            }
            if (next != null) {
                Integer leg = legMinutes(candidate.get(candidate.size() - 1), next);
                if (leg == null) {
                    return 0;
                }
                newMinutes += leg;
            }
            if (newMinutes >= oldMinutes) {
                return 0;
            }
            int last = newEnd[newEnd.length - 1];
            if (last > Math.max(DAY_END_MINUTE, latestEnd)) {
                return 0;
            }
            if (next != null) {
                Stop oldLast = segment.get(segment.size() - 1);
                int oldArrival = minuteOf(oldLast.end()) + stored.get(pair(oldLast, next));
                int newArrival = last + legMinutes(candidate.get(candidate.size() - 1), next);
                if (newArrival > Math.max(minuteOf(next.start()), oldArrival)) {
                    return 0;
                }
            }

            List<Stop> trialOrder = new ArrayList<>(order);
            int[] trialStart = start.clone();
            int[] trialEnd = end.clone();
            for (int k = 0; k < candidate.size(); k++) {
                trialOrder.set(from + k, candidate.get(k));
                trialStart[from + k] = newStart[k];
                trialEnd[from + k] = newEnd[k];
            }
            Map<UUID, Set<Type>> trial = guardedWarnings(trialOrder, trialStart, trialEnd);
            for (Map.Entry<UUID, Set<Type>> e : trial.entrySet()) {
                if (!originalWarnings.getOrDefault(e.getKey(), Set.of()).containsAll(e.getValue())) {
                    return 0;
                }
            }
            for (int k = 0; k < candidate.size(); k++) {
                order.set(from + k, candidate.get(k));
                start[from + k] = newStart[k];
                end[from + k] = newEnd[k];
            }
            return oldMinutes - newMinutes;
        }

        private Integer legMinutes(Stop from, Stop to) {
            if (from.place().id().equals(to.place().id())) {
                return 0;
            }
            return legs.minutes(from.place(), to.place());
        }

        private Map<UUID, Set<Type>> guardedWarnings(List<Stop> stops, int[] starts, int[] ends) {
            List<Slot> slots = new ArrayList<>();
            for (int i = 0; i < stops.size(); i++) {
                slots.add(new Slot(stops.get(i).activityId(), date, LocalTime.of(starts[i] / 60, starts[i] % 60),
                        LocalTime.of(ends[i] / 60, ends[i] % 60), stops.get(i).place()));
            }
            Map<UUID, Set<Type>> out = new HashMap<>();
            ActivityWarnings.of(slots).forEach((id, ws) -> {
                Set<Type> types = EnumSet.noneOf(Type.class);
                for (Warning w : ws) {
                    if (GUARDED.contains(w.type())) {
                        types.add(w.type());
                    }
                }
                out.put(id, types);
            });
            return out;
        }

        List<Placed> placed() {
            Map<UUID, LocalTime> previous = new HashMap<>();
            original.forEach(s -> previous.put(s.activityId(), s.start()));
            List<Placed> out = new ArrayList<>();
            for (int i = 0; i < order.size(); i++) {
                Stop s = order.get(i);
                out.add(new Placed(s.activityId(), LocalTime.of(start[i] / 60, start[i] % 60),
                        LocalTime.of(end[i] / 60, end[i] % 60), previous.get(s.activityId()), s.held()));
            }
            out.sort(Comparator.comparing(Placed::start).thenComparing(Placed::end));
            return out;
        }
    }
}
