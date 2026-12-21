package com.aitravelplanner.assistant.domain;

import com.aitravelplanner.itinerary.domain.ActivityWarnings;
import com.aitravelplanner.itinerary.domain.ChoiceLists;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.domain.DiningChoices;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlaceType;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Áp thao tác AI đề xuất lên lịch trình và kiểm hợp lệ (TASK-075 FR-T075-1, §6) — hàm thuần. Một thao tác không hợp lệ
 * ⇒ bỏ cả đề xuất, không áp một phần.
 */
public final class ChangeDraft {

    static final int DEFAULT_VISIT_MINUTES = 60;
    private static final int MAX_KEPT_GAP = 30;
    private static final int LAST_MINUTE = 23 * 60 + 59;

    private ChangeDraft() {
    }

    public enum Operation { SET_TIME, MOVE_DAY, REPLACE_PLACE, ADD, REMOVE, SET_DINING, SET_LODGING }

    /** Thao tác chưa kiểm; {@code null} ở field không có hoặc ID lạ. */
    public record Op(Operation operation, UUID activityId, UUID placeId, Integer dayIndex, LocalTime start,
                     LocalTime end) {
    }

    /** @param dining quán của ngày theo hạng */
    public record Day(int dayIndex, LocalDate date, UUID destinationId, List<Activity> activities,
                      List<Choice> dining) {
    }

    /** Một quán hoặc nơi ở đang nằm trong lựa chọn của lịch trình. */
    public record Choice(UUID id, String name) {
    }

    /** @param choices nơi ở của điểm đến theo hạng */
    public record Stay(UUID destinationId, List<Choice> choices) {
    }

    public record Activity(UUID id, Place place, LocalTime start, LocalTime end, boolean pinned) {
    }

    /** Giờ đi của ngày đầu, giờ về của ngày cuối (giờ địa phương); {@code null} là không giới hạn. */
    public record Bounds(LocalDateTime departure, LocalDateTime comeback) {

        public static final Bounds NONE = new Bounds(null, null);
    }

    public enum ChangeKind {
        CHANGE_TIME("change_time"), MOVE_DAY("move_day"), REPLACE_PLACE("replace_place"), ADD("add"),
        REMOVE("remove"), CHANGE_DINING("change_dining"), CHANGE_LODGING("change_lodging");

        private final String value;

        ChangeKind(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public record Slot(LocalDate date, LocalTime start, LocalTime end, Place place) {
    }

    /** {@code before} null khi thêm, {@code after} null khi bỏ. */
    public record Change(ChangeKind kind, UUID activityId, Slot before, Slot after, boolean openingHoursUnknown) {
    }

    /**
     * Đổi lựa chọn hạng 1 của quán hoặc nơi ở.
     *
     * @param date     ngày của quán, {@code null} khi đổi nơi ở
     * @param before   {@code null} khi chưa có lựa chọn nào
     * @param until    ngày cuối cùng lựa chọn này còn dùng tới
     * @param placeIds danh sách mới theo hạng, nơi mới đứng đầu
     */
    public record ChoiceChange(ChangeKind kind, LocalDate date, UUID destinationId, Choice before, Choice after,
                               boolean openingHoursUnknown, LocalDate until, List<UUID> placeIds) {
    }

    /** Lịch sau khi đổi; {@code id} null là hoạt động mới. */
    public record NewDay(LocalDate date, List<NewActivity> activities) {
    }

    public record NewActivity(UUID id, UUID placeId, LocalTime start, LocalTime end) {
    }

    public sealed interface Result permits Ready, Refused {
    }

    public record Ready(List<Change> changes, List<NewDay> days, List<ChoiceChange> choices) implements Result {

        /** Danh sách quán mới, chỉ ngày có đổi. */
        public Map<LocalDate, List<UUID>> dining() {
            return choices.stream().filter(c -> c.kind() == ChangeKind.CHANGE_DINING)
                    // Đổi cả quán ăn lẫn quán cà phê của một ngày: lần sau tính trên kết quả lần trước
                    .collect(Collectors.toMap(ChoiceChange::date, ChoiceChange::placeIds, (first, last) -> last));
        }

        /** Danh sách nơi ở mới, chỉ điểm đến có đổi. */
        public Map<UUID, List<UUID>> lodging() {
            return choices.stream().filter(c -> c.kind() == ChangeKind.CHANGE_LODGING)
                    .collect(Collectors.toMap(ChoiceChange::destinationId, ChoiceChange::placeIds));
        }
    }

    /** @param pinnedPlace tên nơi đã cố định, chỉ khi {@link UnsupportedReason#PINNED} */
    public record Refused(UnsupportedReason reason, String pinnedPlace) implements Result {
    }

    /** Một hoạt động trong lúc áp thao tác; {@code original} null là hoạt động mới. */
    private static final class Item {
        final Activity original;
        final Slot before;
        Day day;
        Place place;
        LocalTime start;
        LocalTime end;
        boolean touched;
        boolean removed;

        Item(Activity original, Day day) {
            this.original = original;
            this.day = day;
            this.place = original.place();
            this.start = original.start();
            this.end = original.end();
            this.before = new Slot(day.date(), start, end, place);
        }

        Item(Day day, Place place, LocalTime start, LocalTime end) {
            this.original = null;
            this.before = null;
            this.day = day;
            this.place = place;
            this.start = start;
            this.end = end;
            this.touched = true;
        }

        Slot after() {
            return new Slot(day.date(), start, end, place);
        }
    }

    private static final class Refusal extends RuntimeException {
        final transient Refused refused;

        Refusal(UnsupportedReason reason, String pinnedPlace) {
            super(null, null, false, false);
            this.refused = new Refused(reason, pinnedPlace);
        }
    }

    /**
     * @param allowed địa điểm đã gửi cho AI, theo id
     * @param now     giờ địa phương hiện tại
     */
    public static Result evaluate(List<Day> days, List<Stay> stays, Map<UUID, Place> allowed, Bounds bounds,
                                  LocalDateTime now, List<Op> ops) {
        try {
            List<Op> all = ops.stream().flatMap(op -> diningAsChoice(op, days, allowed)).toList();
            List<ChoiceChange> choices = choices(days, stays, allowed, now.toLocalDate(),
                    all.stream().filter(ChangeDraft::isChoice).toList());
            return apply(days, allowed, bounds, now, all.stream().filter(op -> !isChoice(op)).toList(), choices);
        } catch (Refusal r) {
            return r.refused;
        }
    }

    /**
     * Quán không phải hoạt động có giờ. "Bỏ Chợ Cồn, kiếm quán cà phê" ⇒ bỏ hoạt động và chọn quán đó cho ngày; thêm
     * quán vào ngày ⇒ chọn quán cho ngày.
     */
    private static Stream<Op> diningAsChoice(Op op, List<Day> days, Map<UUID, Place> allowed) {
        Place place = op.placeId() == null ? null : allowed.get(op.placeId());
        if (place == null || place.type() != PlaceType.DINING) {
            return Stream.of(op);
        }
        if (op.operation() == Operation.ADD) {
            return Stream.of(new Op(Operation.SET_DINING, null, op.placeId(), op.dayIndex(), null, null));
        }
        if (op.operation() == Operation.REPLACE_PLACE) {
            Integer day = days.stream().filter(d -> d.activities().stream().anyMatch(a -> a.id().equals(op.activityId())))
                    .map(Day::dayIndex).findFirst().orElse(null);
            return Stream.of(new Op(Operation.REMOVE, op.activityId(), null, null, null, null),
                    new Op(Operation.SET_DINING, null, op.placeId(), day, null, null));
        }
        return Stream.of(op);
    }

    private static boolean isChoice(Op op) {
        return op.operation() == Operation.SET_DINING || op.operation() == Operation.SET_LODGING;
    }

    /**
     * Quán đổi theo ngày, nơi ở theo điểm đến; hai thao tác cho cùng một chỗ ⇒ bỏ cả đề xuất. Quán ăn và quán cà phê
     * của một ngày là hai chỗ.
     */
    private static List<ChoiceChange> choices(List<Day> days, List<Stay> stays, Map<UUID, Place> allowed,
                                              LocalDate today, List<Op> ops) {
        List<ChoiceChange> out = new ArrayList<>();
        Map<Integer, List<Choice>> dining = new HashMap<>();
        for (Op op : ops) {
            Place place = op.placeId() == null ? null : allowed.get(op.placeId());
            ChoiceChange change = op.operation() == Operation.SET_DINING ? dining(op, days, dining, place, today)
                    : lodging(days, stays, place, today);
            if (out.stream().anyMatch(c -> c.kind() == change.kind() && Objects.equals(c.date(), change.date())
                    && c.destinationId().equals(change.destinationId())
                    && (c.kind() == ChangeKind.CHANGE_LODGING || isCafe(c.after()) == isCafe(change.after())))) {
                throw invalid();
            }
            out.add(change);
        }
        return out;
    }

    /** @param changed quán của những ngày đã đổi ở thao tác trước, theo {@code dayIndex} */
    private static ChoiceChange dining(Op op, List<Day> days, Map<Integer, List<Choice>> changed, Place place,
                                       LocalDate today) {
        Day day = days.stream().filter(d -> op.dayIndex() != null && d.dayIndex() == op.dayIndex()).findFirst()
                .orElseThrow(ChangeDraft::invalid);
        if (day.date().isBefore(today)) {
            throw new Refusal(UnsupportedReason.PAST_DAY, null);
        }
        if (place == null || place.type() != PlaceType.DINING || !day.destinationId().equals(place.destinationId())
                || DiningChoices.closedForMeals(place, day.date())) {
            throw new Refusal(UnsupportedReason.NO_ALTERNATIVE, null);
        }
        Choice after = new Choice(place.id(), place.name());
        List<Choice> current = changed.getOrDefault(day.dayIndex(), day.dining());
        Choice before = current.stream().filter(c -> isCafe(c) == isCafe(after)).findFirst().orElse(null);
        if (before != null && before.id().equals(after.id())) {
            throw new Refusal(UnsupportedReason.NO_ALTERNATIVE, null);
        }
        List<Choice> list = withDining(current, after);
        changed.put(day.dayIndex(), list);
        boolean unknownHours = place.openingHours() == null || place.openingHours().status() != DataStatus.KNOWN;
        return new ChoiceChange(ChangeKind.CHANGE_DINING, day.date(), day.destinationId(), before, after, unknownHours,
                day.date(), list.stream().map(Choice::id).toList());
    }

    /** Quán mới đứng đầu loại của nó; loại còn lại giữ nơi đang chọn. Quán ăn trước quán cà phê, tối đa 3 (TASK-043). */
    private static List<Choice> withDining(List<Choice> current, Choice added) {
        List<Choice> all = Stream.concat(Stream.of(added),
                current.stream().filter(c -> !c.id().equals(added.id()))).toList();
        List<Choice> cafes = all.stream().filter(ChangeDraft::isCafe).toList();
        List<Choice> restaurants = all.stream().filter(c -> !isCafe(c))
                .limit(ChoiceLists.MAX_CHOICES - Math.min(1, cafes.size())).toList();
        return Stream.concat(restaurants.stream(), cafes.stream()).limit(ChoiceLists.MAX_CHOICES).toList();
    }

    private static boolean isCafe(Choice c) {
        return DiningChoices.isCafe(c.name());
    }

    private static ChoiceChange lodging(List<Day> days, List<Stay> stays, Place place, LocalDate today) {
        Stay stay = place == null || place.type() != PlaceType.LODGING ? null : stays.stream()
                .filter(s -> s.destinationId().equals(place.destinationId())).findFirst().orElse(null);
        if (stay == null) {
            throw new Refusal(UnsupportedReason.NO_ALTERNATIVE, null);
        }
        LocalDate last = days.stream().filter(d -> d.destinationId().equals(stay.destinationId())).map(Day::date)
                .max(Comparator.naturalOrder()).orElseThrow(ChangeDraft::invalid);
        if (last.isBefore(today)) {
            throw new Refusal(UnsupportedReason.PAST_DAY, null);
        }
        // Nơi mới lên hạng 1, các nơi cũ lùi một hạng, giữ tối đa 3
        Choice before = stay.choices().isEmpty() ? null : stay.choices().get(0);
        if (before != null && before.id().equals(place.id())) {
            throw new Refusal(UnsupportedReason.NO_ALTERNATIVE, null);
        }
        List<UUID> ids = Stream.concat(Stream.of(place.id()), stay.choices().stream().map(Choice::id)
                .filter(id -> !id.equals(place.id()))).limit(ChoiceLists.MAX_CHOICES).toList();
        return new ChoiceChange(ChangeKind.CHANGE_LODGING, null, stay.destinationId(), before,
                new Choice(place.id(), place.name()), false, last, ids);
    }

    private static Result apply(List<Day> days, Map<UUID, Place> allowed, Bounds bounds, LocalDateTime now,
                                List<Op> ops, List<ChoiceChange> choices) {
        List<Item> items = new ArrayList<>();
        days.forEach(d -> d.activities().forEach(a -> items.add(new Item(a, d))));
        // Lý do nêu theo thứ tự: dữ liệu lạ ⇒ ngày đã qua ⇒ đã cố định ⇒ giờ (§6)
        ops.forEach(op -> requireKnown(op, items, days, allowed));
        for (Op op : ops) {
            Item item = find(items, op.activityId());
            if (needsActivity(op) && isPast(item.day.date(), item.original.start(), now)
                    || targetDay(op, days) != null && targetDay(op, days).date().isBefore(now.toLocalDate())) {
                throw new Refusal(UnsupportedReason.PAST_DAY, null);
            }
        }
        for (Op op : ops) {
            if (needsActivity(op) && find(items, op.activityId()).original.pinned()) {
                throw new Refusal(UnsupportedReason.PINNED, find(items, op.activityId()).place.name());
            }
        }
        // Quán ăn, chỗ ở nằm trong lựa chọn của ngày và của điểm đến; xếp thành hoạt động thì tiền ăn bị cộng hai lần
        if (ops.stream().anyMatch(op -> bringsPlace(op) && !isVisit(allowed.get(op.placeId())))) {
            throw new Refusal(UnsupportedReason.NOT_SUPPORTED, null);
        }
        for (Op op : ops) {
            applyOne(op, items, days, allowed);
        }
        ops.stream().filter(op -> op.operation() == Operation.SET_TIME)
                .forEach(op -> pushLater(find(items, op.activityId()), items));
        List<Item> kept = items.stream().filter(i -> !i.removed).toList();
        for (Item i : kept) {
            if (!i.touched || i.before != null && i.before.equals(i.after())) {
                continue;
            }
            if (isPast(i.day.date(), i.start, now)) {
                throw new Refusal(UnsupportedReason.PAST_DAY, null);
            }
            boolean newPlace = i.original == null || !i.original.place().id().equals(i.place.id());
            if (newPlace && kept.stream().anyMatch(k -> k != i && k.place.id().equals(i.place.id()))) {
                throw new Refusal(UnsupportedReason.NO_ALTERNATIVE, null); // nơi này đã có trong lịch
            }
            check(i, kept, bounds);
        }
        List<Change> changes = changes(items);
        if (changes.isEmpty() && choices.isEmpty()) {
            throw new Refusal(UnsupportedReason.NOT_SUPPORTED, null);
        }
        return new Ready(changes, days.stream()
                .map(d -> new NewDay(d.date(), kept.stream().filter(i -> i.day == d)
                        .sorted(Comparator.comparing((Item i) -> i.start).thenComparing(i -> i.end))
                        .map(i -> new NewActivity(i.original == null ? null : i.original.id(), i.place.id(), i.start,
                                i.end))
                        .toList()))
                .toList(), choices);
    }

    private static void requireKnown(Op op, List<Item> items, List<Day> days, Map<UUID, Place> allowed) {
        boolean known = op.operation() != null
                && (!needsActivity(op) || find(items, op.activityId()) != null)
                && (op.operation() != Operation.MOVE_DAY && op.operation() != Operation.ADD
                    || targetDay(op, days) != null)
                && (op.operation() != Operation.REPLACE_PLACE && op.operation() != Operation.ADD
                    || op.placeId() != null && allowed.containsKey(op.placeId()))
                && (op.operation() != Operation.ADD || op.start() != null)
                && (op.operation() != Operation.SET_TIME || op.start() != null || op.end() != null);
        if (!known) {
            throw invalid();
        }
    }

    private static boolean bringsPlace(Op op) {
        return op.operation() == Operation.ADD || op.operation() == Operation.REPLACE_PLACE;
    }

    private static boolean isVisit(Place place) {
        return place.type() != PlaceType.DINING && place.type() != PlaceType.LODGING;
    }

    private static boolean needsActivity(Op op) {
        return op.operation() != Operation.ADD;
    }

    /** Ngày đích của dời và thêm; thao tác khác bỏ qua {@code dayIndex}. */
    private static Day targetDay(Op op, List<Day> days) {
        if (op.operation() != Operation.MOVE_DAY && op.operation() != Operation.ADD || op.dayIndex() == null) {
            return null;
        }
        return days.stream().filter(d -> d.dayIndex() == op.dayIndex()).findFirst().orElse(null);
    }

    private static Item find(List<Item> items, UUID id) {
        return id == null ? null : items.stream()
                .filter(i -> i.original != null && i.original.id().equals(id)).findFirst().orElse(null);
    }

    private static void applyOne(Op op, List<Item> items, List<Day> days, Map<UUID, Place> allowed) {
        if (op.operation() == Operation.ADD) {
            Place place = allowed.get(op.placeId());
            items.add(new Item(targetDay(op, days), place, op.start(),
                    op.end() != null ? op.end() : plus(op.start(), visitMinutes(place))));
            return;
        }
        Item item = find(items, op.activityId());
        if (item.removed) {
            throw invalid();
        }
        item.touched = true;
        switch (op.operation()) {
            case REMOVE -> item.removed = true;
            case MOVE_DAY -> item.day = targetDay(op, days);
            case REPLACE_PLACE -> item.place = allowed.get(op.placeId());
            default -> { }
        }
        if (op.operation() != Operation.REMOVE) {
            setTime(item, op);
        }
    }

    /**
     * Lùi một hoạt động làm nó chồng lên hoạt động sau ⇒ lùi tiếp hoạt động sau, giữ thời lượng và khoảng trống cũ (tối
     * đa {@link #MAX_KEPT_GAP} phút, đủ để di chuyển). Mô hình hay bỏ sót bước này khi lịch dày. Gặp hoạt động đã cố
     * định thì dừng, phần kiểm chồng giờ sẽ từ chối.
     */
    private static void pushLater(Item moved, List<Item> items) {
        if (moved.removed || !moved.day.date().equals(moved.before.date()) || !moved.start.isAfter(moved.before.start())) {
            return;
        }
        List<Item> after = items.stream().filter(i -> !i.removed && i.day == moved.day && i.before != null
                        && i.day.date().equals(i.before.date()) && !i.before.start().isBefore(moved.before.end()))
                .sorted(Comparator.comparing((Item i) -> i.before.start())).toList();
        Item previous = moved;
        for (Item next : after) {
            if (!next.start.isBefore(previous.end) || next.original.pinned()) {
                return;
            }
            int gap = Math.clamp(minuteOf(next.before.start()) - minuteOf(previous.before.end()), 0, MAX_KEPT_GAP);
            int minutes = minuteOf(next.end) - minuteOf(next.start);
            next.start = plus(previous.end, gap);
            next.end = plus(next.start, minutes);
            next.touched = true;
            previous = next;
        }
    }

    /** Thiếu giờ kết thúc ⇒ giữ thời lượng. */
    private static void setTime(Item item, Op op) {
        int minutes = minuteOf(item.end) - minuteOf(item.start);
        if (op.start() != null) {
            item.start = op.start();
            item.end = op.end() != null ? op.end() : plus(op.start(), minutes);
        } else if (op.end() != null) {
            item.end = op.end();
        }
    }

    private static void check(Item i, List<Item> kept, Bounds bounds) {
        boolean placeMoved = i.before == null || !i.day.date().equals(i.before.date())
                || !i.place.id().equals(i.before.place().id());
        if (!i.start.isBefore(i.end)
                || placeMoved && !i.day.destinationId().equals(i.place.destinationId())
                || kept.stream().anyMatch(o -> o != i && o.day == i.day && o.start.isBefore(i.end)
                    && i.start.isBefore(o.end))
                || opening(i, ActivityWarnings.Type.OUTSIDE_OPENING_HOURS)
                || outside(i, bounds)) {
            throw invalid();
        }
    }

    /** Đổi nơi mà giữ nguyên giờ thì không xét: giờ đó người dùng đã có từ trước. */
    private static boolean outside(Item i, Bounds bounds) {
        LocalDate date = i.day.date();
        boolean timeChanged = i.before == null || !date.equals(i.before.date()) || !i.start.equals(i.before.start())
                || !i.end.equals(i.before.end());
        return timeChanged && (bounds.departure() != null && date.atTime(i.start).isBefore(bounds.departure())
                || bounds.comeback() != null && date.atTime(i.end).isAfter(bounds.comeback()));
    }

    private static boolean opening(Item i, ActivityWarnings.Type type) {
        UUID key = i.place.id();
        return ActivityWarnings.of(List.of(new ActivityWarnings.Slot(key, i.day.date(), i.start, i.end, i.place)))
                .get(key).stream().anyMatch(w -> w.type() == type);
    }

    private static List<Change> changes(List<Item> items) {
        List<Change> out = new ArrayList<>();
        for (Item i : items) {
            UUID id = i.original == null ? null : i.original.id();
            if (i.removed) {
                out.add(new Change(ChangeKind.REMOVE, id, i.before, null, false));
                continue;
            }
            Slot after = i.after();
            if (Objects.equals(i.before, after)) {
                continue;
            }
            ChangeKind kind = i.before == null ? ChangeKind.ADD
                    : !i.before.place().id().equals(after.place().id()) ? ChangeKind.REPLACE_PLACE
                    : !i.before.date().equals(after.date()) ? ChangeKind.MOVE_DAY : ChangeKind.CHANGE_TIME;
            out.add(new Change(kind, id, i.before, after,
                    opening(i, ActivityWarnings.Type.OPENING_HOURS_UNKNOWN)));
        }
        out.sort(Comparator.comparing((Change c) -> shown(c).date()).thenComparing(c -> shown(c).start()));
        return List.copyOf(out);
    }

    private static Slot shown(Change c) {
        return c.before() == null ? c.after() : c.before();
    }

    private static boolean isPast(LocalDate date, LocalTime start, LocalDateTime now) {
        return !date.atTime(start).isAfter(now);
    }

    private static int visitMinutes(Place place) {
        Place.VisitDuration d = place.visitDuration();
        return d != null && d.status() == DataStatus.KNOWN && d.minutes() != null && d.minutes() > 0 ? d.minutes()
                : DEFAULT_VISIT_MINUTES;
    }

    private static int minuteOf(LocalTime t) {
        return t.getHour() * 60 + t.getMinute();
    }

    private static LocalTime plus(LocalTime start, int minutes) {
        int end = minuteOf(start) + minutes;
        if (end > LAST_MINUTE) {
            throw invalid();
        }
        return LocalTime.of(end / 60, end % 60);
    }

    private static Refusal invalid() {
        return new Refusal(UnsupportedReason.NO_VALID_SCHEDULE, null);
    }
}
