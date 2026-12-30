package com.aitravelplanner.assistant.domain;

import com.aitravelplanner.itinerary.domain.ActivityWarnings;
import com.aitravelplanner.costing.domain.MealSlots;
import com.aitravelplanner.itinerary.domain.ChoiceLists;
import com.aitravelplanner.itinerary.domain.ChoiceLists.MealPick;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.domain.DiningChoices;
import com.aitravelplanner.planner.domain.DiningChoices.Meal;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlaceType;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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

    public enum Operation { SET_TIME, MOVE_DAY, REPLACE_PLACE, ADD, REMOVE, SET_DINING, REMOVE_DINING, SET_LODGING }

    /**
     * Thao tác chưa kiểm; {@code null} ở field không có hoặc ID lạ.
     *
     * @param meal            bữa AI chọn cho quán ({@code SET_DINING}); code quyết lại (TASK-081 §6)
     * @param replacedPlaceId quán cà phê đang chọn bị thay; {@code null} ⇒ thêm nếu còn chỗ
     */
    public record Op(Operation operation, UUID activityId, UUID placeId, Integer dayIndex, LocalTime start,
                     LocalTime end, Meal meal, UUID replacedPlaceId) {

        public Op(Operation operation, UUID activityId, UUID placeId, Integer dayIndex, LocalTime start,
                  LocalTime end) {
            this(operation, activityId, placeId, dayIndex, start, end, null, null);
        }
    }

    /**
     * @param dining quán của ngày theo bữa (đã suy ra bữa cho dòng cũ, TASK-080)
     * @param slots  bữa có trong ngày theo giờ đi, giờ về
     */
    public record Day(int dayIndex, LocalDate date, UUID destinationId, List<Activity> activities,
                      List<Dining> dining, MealSlots slots) {

        public Day(int dayIndex, LocalDate date, UUID destinationId, List<Activity> activities, List<Dining> dining) {
            this(dayIndex, date, destinationId, activities, dining, MealSlots.ALL);
        }
    }

    /** Một dòng quán của ngày. */
    public record Dining(Meal meal, UUID id, String name, boolean selected) {

        Choice choice() {
            return new Choice(id, name);
        }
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
     * Đổi quán của một bữa hoặc lựa chọn hạng 1 của nơi ở.
     *
     * @param date     ngày của quán, {@code null} khi đổi nơi ở
     * @param before   {@code null} khi chưa có lựa chọn nào (thêm quán cà phê)
     * @param after    {@code null} khi bỏ quán cà phê
     * @param until    ngày cuối cùng lựa chọn này còn dùng tới
     * @param placeIds nơi ở: danh sách mới theo hạng, nơi mới đứng đầu; quán: rỗng
     * @param meal     bữa của quán, {@code null} khi đổi nơi ở
     * @param pick     quán mới của bữa đó, {@code null} khi đổi nơi ở
     */
    public record ChoiceChange(ChangeKind kind, LocalDate date, UUID destinationId, Choice before, Choice after,
                               boolean openingHoursUnknown, LocalDate until, List<UUID> placeIds, Meal meal,
                               MealPick pick) {
    }

    /** Lịch sau khi đổi; {@code id} null là hoạt động mới. */
    public record NewDay(LocalDate date, List<NewActivity> activities) {
    }

    public record NewActivity(UUID id, UUID placeId, LocalTime start, LocalTime end) {
    }

    public sealed interface Result permits Ready, Refused {
    }

    public record Ready(List<Change> changes, List<NewDay> days, List<ChoiceChange> choices) implements Result {

        /** Quán mới của những bữa có đổi, chỉ ngày có đổi; mỗi bữa một lần. */
        public Map<LocalDate, Map<Meal, MealPick>> dining() {
            Map<LocalDate, Map<Meal, MealPick>> out = new LinkedHashMap<>();
            choices.stream().filter(c -> c.kind() == ChangeKind.CHANGE_DINING).forEach(c -> out
                    .computeIfAbsent(c.date(), d -> new EnumMap<>(Meal.class)).put(c.meal(), c.pick()));
            return out;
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
        return evaluate(days, stays, allowed, bounds, now, ops, Set.of());
    }

    /** @param asked bữa người dùng nêu trong câu ("ăn trưa", "quán cà phê"); rỗng khi không nêu */
    public static Result evaluate(List<Day> days, List<Stay> stays, Map<UUID, Place> allowed, Bounds bounds,
                                  LocalDateTime now, List<Op> ops, Set<Meal> asked) {
        try {
            requireNoOwnPlace(days, ops);
            List<Op> all = ops.stream().flatMap(op -> diningAsChoice(op, days, allowed, asked)).toList();
            List<ChoiceChange> choices = choices(days, stays, allowed, asked, now.toLocalDate(),
                    all.stream().filter(ChangeDraft::isChoice).toList());
            return apply(days, allowed, bounds, now, all.stream().filter(op -> !isChoice(op)).toList(), choices);
        } catch (Refusal r) {
            return r.refused;
        }
    }

    /**
     * La Cà không sửa nơi người dùng tự thêm (TASK-171 §6.1). Xét trước mọi lý do khác: lý do đã cố định nêu tên nơi, mà
     * tên này không được vào câu trả lời và hội thoại gửi AI.
     */
    private static void requireNoOwnPlace(List<Day> days, List<Op> ops) {
        Set<UUID> own = days.stream().flatMap(d -> d.activities().stream()).filter(a -> a.place().origin().isCustom())
                .map(Activity::id).collect(Collectors.toSet());
        if (ops.stream().anyMatch(op -> !isChoice(op) && op.operation() != Operation.ADD && op.activityId() != null
                && own.contains(op.activityId()))) {
            throw new Refusal(UnsupportedReason.NOT_SUPPORTED, null);
        }
    }

    /**
     * Quán không phải hoạt động có giờ. "Bỏ Chợ Cồn, kiếm quán cà phê" ⇒ bỏ hoạt động và chọn quán đó cho bữa: quán cà
     * phê vào chỗ cà phê, quán ăn vào bữa có khung giờ chứa hoạt động bị bỏ (FR-T081-4); thêm quán vào ngày ⇒ chọn
     * quán cho bữa.
     */
    private static Stream<Op> diningAsChoice(Op op, List<Day> days, Map<UUID, Place> allowed, Set<Meal> asked) {
        Place place = op.placeId() == null ? null : allowed.get(op.placeId());
        if (place == null || place.type() != PlaceType.DINING) {
            return Stream.of(op);
        }
        if (op.operation() == Operation.ADD) {
            return Stream.of(new Op(Operation.SET_DINING, null, op.placeId(), op.dayIndex(), null, null, op.meal(),
                    op.replacedPlaceId()));
        }
        if (op.operation() == Operation.REPLACE_PLACE) {
            Day day = days.stream().filter(d -> d.activities().stream().anyMatch(a -> a.id().equals(op.activityId())))
                    .findFirst().orElse(null);
            Activity removed = day == null ? null : day.activities().stream()
                    .filter(a -> a.id().equals(op.activityId())).findFirst().orElseThrow();
            Meal meal = DiningChoices.isCafePlace(place) ? Meal.CAFE : onlyRestaurantMeal(asked);
            if (meal == null && removed != null) {
                meal = mealAround(removed.start(), removed.end());
            }
            if (meal == null) {
                throw new Refusal(UnsupportedReason.MEAL_UNCLEAR, null);
            }
            return Stream.of(new Op(Operation.REMOVE, op.activityId(), null, null, null, null),
                    new Op(Operation.SET_DINING, null, op.placeId(), day == null ? null : day.dayIndex(), null, null,
                            meal, op.replacedPlaceId()));
        }
        return Stream.of(op);
    }

    /** Bữa trưa hoặc tối có khung giờ trùng hoạt động nhiều hơn; không trùng khung nào ⇒ {@code null}. */
    static Meal mealAround(LocalTime start, LocalTime end) {
        long lunch = overlap(start, end, MealSlots.LUNCH_FROM, MealSlots.LUNCH_TO);
        long dinner = overlap(start, end, MealSlots.DINNER_FROM, MealSlots.DINNER_TO);
        return lunch == 0 && dinner == 0 ? null : lunch >= dinner ? Meal.LUNCH : Meal.DINNER;
    }

    private static long overlap(LocalTime start, LocalTime end, LocalTime from, LocalTime to) {
        LocalTime a = start.isAfter(from) ? start : from;
        LocalTime b = end.isBefore(to) ? end : to;
        return Math.max(0, java.time.Duration.between(a, b).toMinutes());
    }

    /** Câu nêu đúng một trong hai bữa trưa, tối ⇒ bữa đó. */
    private static Meal onlyRestaurantMeal(Set<Meal> asked) {
        List<Meal> meals = asked.stream().filter(m -> m != Meal.CAFE).toList();
        return meals.size() == 1 ? meals.get(0) : null;
    }

    private static boolean isChoice(Op op) {
        return op.operation() == Operation.SET_DINING || op.operation() == Operation.REMOVE_DINING
                || op.operation() == Operation.SET_LODGING;
    }

    /**
     * Quán đổi theo bữa của ngày, nơi ở theo điểm đến; hai thao tác cho cùng một chỗ ⇒ bỏ cả đề xuất (TASK-081 §6).
     */
    private static List<ChoiceChange> choices(List<Day> days, List<Stay> stays, Map<UUID, Place> allowed,
                                              Set<Meal> asked, LocalDate today, List<Op> ops) {
        List<ChoiceChange> out = new ArrayList<>();
        Map<Integer, List<Dining>> dining = new HashMap<>();
        for (Op op : ops) {
            Place place = op.placeId() == null ? null : allowed.get(op.placeId());
            ChoiceChange change = op.operation() == Operation.SET_LODGING ? lodging(days, stays, place, today)
                    : dining(op, days, dining, place, asked, today);
            if (out.stream().anyMatch(c -> c.kind() == change.kind() && Objects.equals(c.date(), change.date())
                    && c.destinationId().equals(change.destinationId()) && c.meal() == change.meal())) {
                throw invalid();
            }
            out.add(change);
        }
        return out;
    }

    /**
     * Đổi quán của một bữa. Trưa, tối: quán mới đang chọn, quán cũ thành dự phòng. Cà phê: thay đúng quán được gọi,
     * còn chỗ thì thêm, đủ 2 thì thay quán thứ hai; bỏ quán cà phê ⇒ bỏ khỏi chỗ đang chọn.
     *
     * @param changed quán của những ngày đã đổi ở thao tác trước, theo {@code dayIndex}
     */
    private static ChoiceChange dining(Op op, List<Day> days, Map<Integer, List<Dining>> changed, Place place,
                                       Set<Meal> asked, LocalDate today) {
        Day day = days.stream().filter(d -> op.dayIndex() != null && d.dayIndex() == op.dayIndex()).findFirst()
                .orElseThrow(ChangeDraft::invalid);
        if (day.date().isBefore(today)) {
            throw new Refusal(UnsupportedReason.PAST_DAY, null);
        }
        List<Dining> rows = changed.getOrDefault(day.dayIndex(), day.dining());
        if (op.operation() == Operation.REMOVE_DINING) {
            return removeCafe(op, day, rows, changed);
        }
        if (place == null || place.type() != PlaceType.DINING || !day.destinationId().equals(place.destinationId())) {
            throw new Refusal(UnsupportedReason.NO_ALTERNATIVE, null);
        }
        Meal meal = mealOf(op, place, day, asked);
        if (DiningChoices.closedFor(place, day.date(), meal)
                || rows.stream().anyMatch(r -> r.id().equals(place.id()) && r.meal() != meal)) {
            throw new Refusal(UnsupportedReason.NO_ALTERNATIVE, null);
        }
        List<Dining> mine = rows.stream().filter(r -> r.meal() == meal).toList();
        List<UUID> selected = new ArrayList<>(mine.stream().filter(Dining::selected).map(Dining::id).toList());
        List<UUID> alternatives = new ArrayList<>(mine.stream().filter(r -> !r.selected()).map(Dining::id).toList());
        if (selected.contains(place.id())) {
            throw new Refusal(UnsupportedReason.NO_ALTERNATIVE, null);
        }
        alternatives.remove(place.id());
        UUID replaced;
        if (meal != Meal.CAFE) {
            replaced = selected.isEmpty() ? null : selected.get(0);
            selected = new ArrayList<>(List.of(place.id()));
        } else {
            replaced = op.replacedPlaceId() != null && selected.contains(op.replacedPlaceId()) ? op.replacedPlaceId()
                    : selected.size() < DiningChoices.selectedLimit(Meal.CAFE) ? null : selected.get(1);
            if (replaced == null) {
                selected.add(place.id());
            } else {
                selected.set(selected.indexOf(replaced), place.id());
            }
        }
        if (replaced != null) {
            alternatives = new ArrayList<>(List.of(replaced));
        }
        Choice before = replaced == null ? null : rows.stream().filter(r -> r.id().equals(replaced)).findFirst()
                .map(Dining::choice).orElseThrow();
        Choice after = new Choice(place.id(), place.name());
        changed.put(day.dayIndex(), withMeal(rows, meal, selected, alternatives, place));
        boolean unknownHours = place.openingHours() == null || place.openingHours().status() != DataStatus.KNOWN;
        return new ChoiceChange(ChangeKind.CHANGE_DINING, day.date(), day.destinationId(), before, after, unknownHours,
                day.date(), List.of(), meal, new MealPick(selected, alternatives));
    }

    /** Bỏ một quán cà phê đang chọn; dự phòng giữ nguyên. Quán ăn không bỏ được: mỗi bữa cần một quán. */
    private static ChoiceChange removeCafe(Op op, Day day, List<Dining> rows, Map<Integer, List<Dining>> changed) {
        Dining target = rows.stream().filter(r -> r.meal() == Meal.CAFE && r.selected() && r.id().equals(op.placeId()))
                .findFirst().orElseThrow(() -> new Refusal(UnsupportedReason.NO_ALTERNATIVE, null));
        List<UUID> selected = rows.stream().filter(r -> r.meal() == Meal.CAFE && r.selected() && r != target)
                .map(Dining::id).toList();
        List<UUID> alternatives = rows.stream().filter(r -> r.meal() == Meal.CAFE && !r.selected()).map(Dining::id)
                .toList();
        changed.put(day.dayIndex(), rows.stream().filter(r -> r != target).toList());
        return new ChoiceChange(ChangeKind.CHANGE_DINING, day.date(), day.destinationId(), target.choice(), null,
                false, day.date(), List.of(), Meal.CAFE, new MealPick(selected, alternatives));
    }

    /**
     * Bữa của quán, code quyết (TASK-081 §6): quán cà phê chỉ vào chỗ cà phê, quán ăn chỉ vào trưa hoặc tối. Quán ăn
     * theo thứ tự: bữa người dùng nêu, bữa AI chọn, bữa duy nhất của ngày; không rõ ⇒ hỏi lại.
     */
    private static Meal mealOf(Op op, Place place, Day day, Set<Meal> asked) {
        if (DiningChoices.isCafePlace(place)) {
            if (op.meal() != null && op.meal() != Meal.CAFE || !asked.isEmpty() && !asked.contains(Meal.CAFE)) {
                throw new Refusal(UnsupportedReason.NO_ALTERNATIVE, null);
            }
            return Meal.CAFE;
        }
        List<Meal> restaurants = asked.stream().filter(m -> m != Meal.CAFE).toList();
        if (op.meal() == Meal.CAFE || !asked.isEmpty() && restaurants.isEmpty()) {
            throw new Refusal(UnsupportedReason.NO_ALTERNATIVE, null);
        }
        if (restaurants.size() == 1) {
            return restaurants.get(0);
        }
        if (op.meal() != null) {
            return op.meal();
        }
        if (day.slots().lunch() != day.slots().dinner()) {
            return day.slots().lunch() ? Meal.LUNCH : Meal.DINNER;
        }
        throw new Refusal(UnsupportedReason.MEAL_UNCLEAR, null);
    }

    /** Dòng của ngày sau khi thay bữa {@code meal}; thứ tự bữa trưa, tối, cà phê. */
    private static List<Dining> withMeal(List<Dining> rows, Meal meal, List<UUID> selected, List<UUID> alternatives,
                                         Place added) {
        Map<UUID, String> names = new HashMap<>();
        rows.forEach(r -> names.put(r.id(), r.name()));
        names.put(added.id(), added.name());
        List<Dining> out = new ArrayList<>(rows.stream().filter(r -> r.meal() != meal).toList());
        selected.forEach(id -> out.add(new Dining(meal, id, names.get(id), true)));
        alternatives.forEach(id -> out.add(new Dining(meal, id, names.get(id), false)));
        out.sort(Comparator.comparing(Dining::meal));
        return out;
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
                new Choice(place.id(), place.name()), false, last, ids, null, null);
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
            applyOne(op, items, days, allowed, now);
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

    private static void applyOne(Op op, List<Item> items, List<Day> days, Map<UUID, Place> allowed,
                                 LocalDateTime now) {
        if (op.operation() == Operation.ADD) {
            Place place = allowed.get(op.placeId());
            Item added = new Item(targetDay(op, days), place, op.start(),
                    op.end() != null ? op.end() : plus(op.start(), visitMinutes(place)));
            endByClosing(added, now);
            items.add(added);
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
     * Nơi mới bắt đầu trong giờ mở cửa mà xong sau giờ đóng cửa ⇒ kéo sớm lên để xong đúng lúc đóng, giữ thời lượng
     * (TASK-178 §6.4). Mô hình hay bỏ sót bước này. Kéo không vừa thì để nguyên, phần kiểm giờ mở cửa sẽ từ chối.
     */
    private static void endByClosing(Item added, LocalDateTime now) {
        Place.OpeningHours hours = added.place.openingHours();
        LocalDate date = added.day.date();
        if (hours == null || hours.status() != DataStatus.KNOWN || hours.weekly() == null) {
            return;
        }
        int dayOfWeek = date.getDayOfWeek().getValue();
        hours.weekly().stream().filter(d -> d.dayOfWeek() == dayOfWeek && !d.closed() && d.periods() != null)
                .flatMap(d -> d.periods().stream())
                .filter(p -> !added.start.isBefore(p.open()) && added.start.isBefore(p.close())
                        && added.end.isAfter(p.close()))
                .findFirst().ifPresent(p -> {
                    int start = minuteOf(p.close()) - (minuteOf(added.end) - minuteOf(added.start));
                    if (start >= minuteOf(p.open()) && !isPast(date, LocalTime.of(start / 60, start % 60), now)) {
                        added.start = LocalTime.of(start / 60, start % 60);
                        added.end = p.close();
                    }
                });
    }

    /**
     * Lùi một hoạt động làm nó chồng lên hoạt động sau ⇒ lùi tiếp hoạt động sau, giữ thời lượng và khoảng trống cũ (tối
     * đa {@link #MAX_KEPT_GAP} phút, đủ để di chuyển). Mô hình hay bỏ sót bước này khi lịch dày. Gặp hoạt động đã cố
     * định hoặc nơi người dùng tự thêm thì dừng, phần kiểm chồng giờ sẽ từ chối.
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
            if (!next.start.isBefore(previous.end) || next.original.pinned() || next.place.origin().isCustom()) {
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
