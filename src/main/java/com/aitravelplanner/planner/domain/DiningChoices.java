package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.costing.domain.MealSlots;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.DiningCategory;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.Place.PriceUnit;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Quán ăn uống của từng ngày trong một phương án, do code chọn, không hỏi AI (TASK-080 §6, OQ-BE-10). Hàm thuần. Mỗi
 * ngày ba chỗ: trưa (1 đang chọn, 1 dự phòng), tối (1 đang chọn, 1 dự phòng), cà phê (2 đang chọn, 1 dự phòng). Trong
 * một chỗ: quán biết chắc đóng ở bữa đó xếp cuối → khớp ít nhất một sở thích → trong {@link #NEAR_METERS} → chưa gợi ý ở
 * ngày trước → không phải quán chay (trưa, tối) → giá thật, giá ước tính theo loại, chưa có giá → không vượt mức trần mỗi
 * suất → số sở thích khớp → quán đáng tin → không phải chuỗi → gần → đánh giá → {@code id} (TASK-141, TASK-159).
 * Một quán không lặp trong cùng ngày; thiếu quán thì để thiếu.
 */
public final class DiningChoices {

    static final int CAFE_CHOICES = 3;
    static final int CAFE_SELECTED = 2;
    /** Quán ngoài bán kính này xếp sau quán trong bán kính, kể cả khi có giá (TASK-141). */
    static final int NEAR_METERS = 3_000;
    static final int MEAL_MINUTES = MealSlots.MEAL_MINUTES;
    /** Quán đáng tin: đủ điểm và đủ lượt đánh giá, hoặc có giá do đội dự án nhập (TASK-159). */
    static final BigDecimal TRUSTED_RATING = new BigDecimal("4.5");
    static final int TRUSTED_RATING_COUNT = 200;
    /** Nhãn nguồn của giá do đội dự án nhập. */
    private static final String MANUAL_SOURCE = "nhập tay";
    private static final Pattern VEGETARIAN_VI = Pattern.compile("(?<!\\p{L})chay(?!\\p{L})");
    private static final Pattern VEGETARIAN_EN = Pattern.compile("vegan|vegetarian|vegeterian|plant[- ]based");
    /** Quán có món thường, chỉ ghi thêm món chay ở cuối tên ("… Cuisine & Vegetarian Food"). */
    private static final Pattern ALSO_VEGETARIAN =
            Pattern.compile("(&|(?<!\\p{L})and(?!\\p{L})|/|,)\\s*(vegetarian|vegan)[^&]*$");
    private static final int[] LUNCH_WINDOW = {11 * 60, 14 * 60};
    private static final int[] DINNER_WINDOW = {17 * 60, 21 * 60};
    private static final List<String> CAFE_WORDS = List.of("coffee", "cafe", "ca phe", "caphe", "tra sua",
            "highlands", "starbucks");
    /** Q5: hằng số, thêm chuỗi = sửa danh sách và test. */
    private static final List<String> CHAINS = List.of("kfc", "pizza hut", "the pizza company", "highlands",
            "starbucks", "the coffee house", "baskin", "phuc long", "jollibee", "lotteria", "mcdonald", "popeyes",
            "domino", "burger king", "texas chicken", "katinat", "trung nguyen", "cong ca phe", "gong cha",
            "dairy queen", "subway");

    private DiningChoices() {
    }

    /** Chỗ ăn uống trong ngày ({@code itinerary-api.md} §3.7 {@code meal}). */
    public enum Meal {
        LUNCH("lunch"), DINNER("dinner"), CAFE("cafe");

        private final String value;

        Meal(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        /** Không khớp ⇒ {@code null}. */
        public static Meal from(String value) {
            for (Meal m : values()) {
                if (m.value.equals(value)) {
                    return m;
                }
            }
            return null;
        }
    }

    /** Cách xét giá quán trưa, tối (TASK-160 §6.2); mức sau chỉ dùng khi phương án vượt hạn chi. */
    public enum PriceOrder {
        /** TASK-159: giá thật trước, rồi giá vừa mức trần. */
        REAL_PRICE_FIRST,
        /** Giá vừa mức trần trước, rồi giá thật. */
        WITHIN_CAP_FIRST,
        /** Giá thấp nhất trước. */
        CHEAPEST_FIRST
    }

    /** Một dòng quán của ngày; {@code selected} = đang chọn, còn lại là dự phòng. */
    public record Choice(Meal meal, Place place, boolean selected) {

        public Choice {
            Objects.requireNonNull(meal, "meal");
            Objects.requireNonNull(place, "place");
        }

        /** Quán dùng tính tiền: trưa, tối đang chọn; không bao giờ cà phê (AC-F23.4). */
        public boolean usedForCost() {
            return selected && meal != Meal.CAFE;
        }
    }

    /** Một hoạt động trong ngày: toạ độ và giờ ({@code null} ⇒ không biết giờ). */
    public record Stop(Place.Coordinates at, LocalTime start, LocalTime end) {
    }

    /**
     * Một ngày lịch của phương án.
     *
     * @param date  ngày, {@code null} ⇒ không xét giờ mở cửa
     * @param stops hoạt động trong ngày (kể cả địa điểm chèn thêm); rỗng ⇒ không xét khoảng cách
     * @param slots bữa nào có trong ngày; {@code null} ⇒ đủ cả
     */
    public record Day(UUID destinationId, LocalDate date, List<Stop> stops, MealSlots slots) {

        public Day {
            Objects.requireNonNull(destinationId, "destinationId");
            stops = stops == null ? List.of() : stops.stream().filter(s -> s != null && s.at() != null).toList();
            slots = slots == null ? MealSlots.ALL : slots;
        }

        /** Không biết giờ hoạt động: cả ba chỗ đo khoảng cách tới mọi địa điểm trong ngày. */
        public static Day of(UUID destinationId, LocalDate date, List<Place.Coordinates> activityCoordinates) {
            return new Day(destinationId, date, activityCoordinates == null ? List.of()
                    : activityCoordinates.stream().map(c -> new Stop(c, null, null)).toList(), MealSlots.ALL);
        }
    }

    /** Như {@link #of(List, Collection, List, Long)}, không xét mức trần. */
    public static List<List<Choice>> of(List<Day> days, Collection<Place> places, List<Interest> interests) {
        return of(days, places, interests, null);
    }

    /**
     * Theo thứ tự ngày; mỗi ngày trưa, tối, cà phê, trong từng chỗ theo hạng. "Đã gợi ý" tính trong lần gọi này.
     *
     * @param mealCapVnd mức trần mỗi suất ({@link MealBudget}), {@code null} ⇒ không xét
     */
    public static List<List<Choice>> of(List<Day> days, Collection<Place> places, List<Interest> interests,
                                        Long mealCapVnd) {
        return of(days, places, interests, mealCapVnd, PriceOrder.REAL_PRICE_FIRST);
    }

    /** Như {@link #of(List, Collection, List, Long)}, với cách xét giá {@code order} cho bữa trưa, tối. */
    public static List<List<Choice>> of(List<Day> days, Collection<Place> places, List<Interest> interests,
                                        Long mealCapVnd, PriceOrder order) {
        Set<Interest> wanted = Set.copyOf(interests);
        Map<UUID, Set<UUID>> shown = new HashMap<>();
        List<List<Choice>> out = new ArrayList<>();
        for (Day day : days) {
            List<Place> dining = places.stream()
                    .filter(p -> p.type() == PlaceType.DINING && day.destinationId().equals(p.destinationId()))
                    .toList();
            Set<UUID> before = shown.computeIfAbsent(day.destinationId(), d -> new HashSet<>());
            List<Choice> picked = pickDay(dining, day, before, wanted, mealCapVnd, order);
            picked.forEach(c -> before.add(c.place().id()));
            out.add(picked);
        }
        return out;
    }

    private static List<Choice> pickDay(List<Place> dining, Day day, Set<UUID> shownBefore, Set<Interest> wanted,
                                        Long mealCapVnd, PriceOrder order) {
        List<Place> restaurants = dining.stream().filter(DiningChoices::isMainMeal).toList();
        List<Place> cafes = dining.stream().filter(DiningChoices::isCafePlace).toList();
        List<Place> lunch = day.slots().lunch() ? ranked(restaurants, shownBefore, wanted,
                p -> closedAt(p, day.date(), LUNCH_WINDOW), lunchAnchors(day), true, mealCapVnd, order) : List.of();
        List<Place> dinner = day.slots().dinner() ? ranked(restaurants, shownBefore, wanted,
                p -> closedAt(p, day.date(), DINNER_WINDOW), dinnerAnchors(day), true, mealCapVnd, order) : List.of();
        List<Place> cafe = day.slots().open() ? ranked(cafes, shownBefore, wanted,
                p -> closedAllDay(p, day.date()), day.stops(), false, mealCapVnd,
                PriceOrder.REAL_PRICE_FIRST) : List.of();

        // Thứ tự chọn: trưa đang chọn → tối đang chọn → dự phòng trưa, tối (§6).
        Set<UUID> used = new HashSet<>();
        Place lunchSelected = next(lunch, used);
        Place dinnerSelected = next(dinner, used);
        Place lunchBackup = next(lunch, used);
        Place dinnerBackup = next(dinner, used);
        List<Choice> out = new ArrayList<>();
        add(out, Meal.LUNCH, lunchSelected, true);
        add(out, Meal.LUNCH, lunchBackup, false);
        add(out, Meal.DINNER, dinnerSelected, true);
        add(out, Meal.DINNER, dinnerBackup, false);
        for (int k = 0; k < CAFE_CHOICES; k++) {
            add(out, Meal.CAFE, next(cafe, used), k < CAFE_SELECTED);
        }
        return List.copyOf(out);
    }

    /** Quán đứng đầu chưa dùng trong ngày; hết ⇒ {@code null}. */
    private static Place next(List<Place> ranked, Set<UUID> used) {
        for (Place p : ranked) {
            if (used.add(p.id())) {
                return p;
            }
        }
        return null;
    }

    private static void add(List<Choice> out, Meal meal, Place place, boolean selected) {
        if (place != null) {
            out.add(new Choice(meal, place, selected));
        }
    }

    /**
     * Trưa: hoạt động ngay trước và ngay sau khoảng nghỉ trưa — khoảng trống trùng 11:00–14:00 nhiều nhất (đủ 60 phút
     * thì lấy khoảng đầu tiên). Không biết giờ, hoặc không có khoảng nào trùng ⇒ mọi hoạt động.
     */
    private static List<Stop> lunchAnchors(Day day) {
        if (day.stops().stream().anyMatch(s -> s.start() == null || s.end() == null)) {
            return day.stops();
        }
        List<Stop> sorted = day.stops().stream().sorted(Comparator.comparing(Stop::start)).toList();
        int from = MealSlots.LUNCH_FROM.toSecondOfDay();
        int to = MealSlots.LUNCH_TO.toSecondOfDay();
        int best = 0;
        List<Stop> out = day.stops();
        Stop before = null;
        for (int k = 0; k <= sorted.size(); k++) {
            Stop after = k < sorted.size() ? sorted.get(k) : null;
            int gapStart = before == null ? from : before.end().toSecondOfDay();
            int gapEnd = after == null ? to : after.start().toSecondOfDay();
            int overlap = Math.min(gapEnd, to) - Math.max(gapStart, from);
            if (overlap > best && !(before == null && after == null)) {
                best = overlap;
                out = new ArrayList<>();
                if (before != null) {
                    out.add(before);
                }
                if (after != null) {
                    out.add(after);
                }
                if (overlap >= MEAL_MINUTES * 60) {
                    break;
                }
            }
            if (after != null && (before == null || after.end().isAfter(before.end()))) {
                before = after;
            }
        }
        return out;
    }

    /** Tối: hoạt động kết thúc muộn nhất; không biết giờ ⇒ mọi hoạt động. */
    private static List<Stop> dinnerAnchors(Day day) {
        if (day.stops().isEmpty() || day.stops().stream().anyMatch(s -> s.end() == null)) {
            return day.stops();
        }
        return List.of(day.stops().stream().max(Comparator.comparing(Stop::end)).orElseThrow());
    }

    /** Một chỗ, xếp theo TASK-159 §6; {@code meal} = bữa trưa, tối (chỗ cà phê không xét quán chay). */
    private static List<Place> ranked(List<Place> group, Set<UUID> shownBefore, Set<Interest> wanted,
                                      Predicate<Place> closed, List<Stop> anchors, boolean meal,
                                      Long mealCapVnd, PriceOrder order) {
        Map<UUID, Double> distance = new HashMap<>();
        Map<UUID, Boolean> isClosed = new HashMap<>();
        Set<UUID> vegetarian = new HashSet<>();
        group.forEach(p -> {
            distance.put(p.id(), distance(p, anchors));
            isClosed.put(p.id(), closed.test(p));
            if (meal && isVegetarian(p.name())) {
                vegetarian.add(p.id());
            }
        });
        return group.stream()
                .sorted(Comparator.<Place, Boolean>comparing(p -> isClosed.get(p.id()))
                        .thenComparing(p -> matches(p, wanted) == 0)
                        .thenComparing(p -> distance.get(p.id()) > NEAR_METERS)
                        .thenComparing(p -> shownBefore.contains(p.id()))
                        .thenComparing(p -> vegetarian.contains(p.id()))
                        .thenComparing(byPrice(order, mealCapVnd))
                        .thenComparingInt(p -> -matches(p, wanted))
                        .thenComparing(p -> !isTrusted(p))
                        .thenComparing(p -> isChain(p.name()))
                        .thenComparingDouble(p -> distance.get(p.id()))
                        .thenComparing(Place::rating, Comparator.nullsLast(Comparator.<BigDecimal>reverseOrder()))
                        .thenComparing(Place::id))
                .toList();
    }

    /** Đường chim bay ngắn nhất tới một mốc; không có mốc ⇒ 0 cho mọi quán; quán thiếu toạ độ ⇒ cuối. */
    private static double distance(Place p, List<Stop> anchors) {
        if (anchors.isEmpty()) {
            return 0;
        }
        if (p.coordinates() == null) {
            return Double.POSITIVE_INFINITY;
        }
        DayOrderOptimizer.Point at = point(p.coordinates());
        return anchors.stream().mapToDouble(s -> DayOrderOptimizer.meters(at, point(s.at()))).min()
                .orElse(Double.POSITIVE_INFINITY);
    }

    private static DayOrderOptimizer.Point point(Place.Coordinates c) {
        return new DayOrderOptimizer.Point(c.lat().doubleValue(), c.lng().doubleValue());
    }

    /** Quán chưa có giá luôn sau quán có giá: thiếu giá không làm phương án rẻ đi (TASK-160 FR-T160-5). */
    private static Comparator<Place> byPrice(PriceOrder order, Long mealCapVnd) {
        Comparator<Place> kind = Comparator.comparingInt(DiningChoices::priceKind);
        return switch (order) {
            case REAL_PRICE_FIRST -> kind.thenComparing(p -> overCap(p, mealCapVnd));
            case WITHIN_CAP_FIRST -> Comparator.<Place, Boolean>comparing(p -> priceKind(p) == 2)
                    .thenComparing(p -> overCap(p, mealCapVnd)).thenComparing(kind);
            case CHEAPEST_FIRST -> Comparator.<Place, Long>comparing(p -> p.hasPrice(PriceUnit.PER_PERSON)
                    ? p.price().amountVnd() : null, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(kind);
        };
    }

    /** 0 = giá thật, 1 = giá ước tính theo loại, 2 = chưa có giá/người. */
    private static int priceKind(Place place) {
        if (!place.hasPrice(PriceUnit.PER_PERSON)) {
            return 2;
        }
        return AiCandidates.ESTIMATED_BY_TYPE.equals(place.price().source()) ? 1 : 0;
    }

    private static boolean overCap(Place place, Long mealCapVnd) {
        return mealCapVnd != null && place.hasPrice(PriceUnit.PER_PERSON) && place.price().amountVnd() > mealCapVnd;
    }

    /** Có điểm mà không biết số lượt thì chỉ xét điểm. */
    private static boolean isTrusted(Place place) {
        if (place.hasPrice(PriceUnit.PER_PERSON) && MANUAL_SOURCE.equals(place.price().source())) {
            return true;
        }
        return place.rating() != null && place.rating().compareTo(TRUSTED_RATING) >= 0
                && (place.ratingCount() == null || place.ratingCount() >= TRUSTED_RATING_COUNT);
    }

    /** Quán chay theo tên, giữ dấu để không nhận "cháy", "chạy" (TASK-159 §6). */
    static boolean isVegetarian(String name) {
        if (name == null) {
            return false;
        }
        String n = Normalizer.normalize(name, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        return VEGETARIAN_VI.matcher(n).find()
                || VEGETARIAN_EN.matcher(ALSO_VEGETARIAN.matcher(n).replaceAll(" ")).find();
    }

    private static int matches(Place place, Set<Interest> wanted) {
        if (place.interestTags() == null) {
            return 0;
        }
        return (int) place.interestTags().stream().distinct().filter(wanted::contains).count();
    }

    /** Quán vào chỗ cà phê: loại {@code cafe}, {@code dessert_drinks}; chưa có loại ⇒ theo tên (TASK-141). */
    public static boolean isCafePlace(Place place) {
        DiningCategory category = place.diningCategory();
        return category == null ? isCafe(place.name())
                : category == DiningCategory.CAFE || category == DiningCategory.DESSERT_DRINKS;
    }

    /** Quán vào bữa trưa, tối: không phải quán cà phê, tráng miệng, bar (TASK-141). */
    static boolean isMainMeal(Place place) {
        return !isCafePlace(place) && place.diningCategory() != DiningCategory.BAR;
    }

    /** Quán cà phê theo tên (Q2): cho quán chưa có loại và lịch lưu trước đây; không trả ra API. */
    public static boolean isCafe(String name) {
        String n = normalize(name);
        return CAFE_WORDS.stream().anyMatch(n::contains);
    }

    /** Quán chuỗi theo tên (FR-T043-4b, Q5). */
    public static boolean isChain(String name) {
        String n = normalize(name);
        return CHAINS.stream().anyMatch(n::contains);
    }

    /**
     * Biết chắc không mở đủ 60 phút liền nhau trong 11:00–14:00 hay 17:00–21:00 ngày {@code date} (FR-T043-3). Chưa
     * biết giờ, không có dòng của thứ đó, hoặc {@code date = null} ⇒ {@code false}.
     */
    public static boolean closedForMeals(Place place, LocalDate date) {
        return closedAt(place, date, LUNCH_WINDOW, DINNER_WINDOW);
    }

    /**
     * Biết chắc đóng ở bữa {@code meal} ngày {@code date}: trưa, tối như {@link #closedAt}; cà phê khi nghỉ cả ngày
     * (TASK-080 §6, TASK-081 §6).
     */
    public static boolean closedFor(Place place, LocalDate date, Meal meal) {
        return switch (meal) {
            case LUNCH -> closedAt(place, date, LUNCH_WINDOW);
            case DINNER -> closedAt(place, date, DINNER_WINDOW);
            case CAFE -> closedAllDay(place, date);
        };
    }

    /** Số quán đang chọn tối đa của bữa: trưa, tối 1; cà phê 2. Mỗi bữa thêm tối đa 1 dự phòng. */
    public static int selectedLimit(Meal meal) {
        return meal == Meal.CAFE ? CAFE_SELECTED : 1;
    }

    /** Biết chắc không mở đủ 60 phút liền nhau trong một trong các khung {@code windows} (phút trong ngày). */
    static boolean closedAt(Place place, LocalDate date, int[]... windows) {
        List<Place.DayHours> today = knownHours(place, date);
        return today != null && today.stream().noneMatch(d -> !d.closed() && d.periods() != null
                && d.periods().stream().anyMatch(p -> covers(p, windows)));
    }

    /** Biết chắc nghỉ cả ngày (quán cà phê, TASK-080 §6). */
    static boolean closedAllDay(Place place, LocalDate date) {
        List<Place.DayHours> today = knownHours(place, date);
        return today != null && today.stream().noneMatch(d -> !d.closed() && d.periods() != null
                && !d.periods().isEmpty());
    }

    /** Giờ của thứ đó khi biết chắc; ngày nghỉ riêng ⇒ rỗng; không biết ⇒ {@code null}. */
    private static List<Place.DayHours> knownHours(Place place, LocalDate date) {
        Place.OpeningHours hours = place.openingHours();
        if (date == null || hours == null) {
            return null;
        }
        if (hours.closedDates() != null && hours.closedDates().contains(date)) {
            return List.of();
        }
        if (hours.status() != DataStatus.KNOWN || hours.weekly() == null) {
            return null;
        }
        int dow = date.getDayOfWeek().getValue();
        List<Place.DayHours> today = hours.weekly().stream().filter(d -> d.dayOfWeek() == dow).toList();
        return today.isEmpty() ? null : today;
    }

    private static boolean covers(Place.Period p, int[]... windows) {
        int open = minutes(p.open());
        int close = minutes(p.close());
        if (close <= open) {
            close += 24 * 60;
        }
        for (int[] w : windows) {
            if (Math.min(close, w[1]) - Math.max(open, w[0]) >= MEAL_MINUTES) {
                return true;
            }
        }
        return false;
    }

    private static int minutes(LocalTime t) {
        return t.getHour() * 60 + t.getMinute();
    }

    /** Quán đang chọn của một bữa; không có ⇒ {@code null}. */
    public static Place selected(List<Choice> day, Meal meal) {
        return day.stream().filter(c -> c.meal() == meal && c.selected()).map(Choice::place).findFirst().orElse(null);
    }

    private static String normalize(String name) {
        if (name == null) {
            return "";
        }
        String n = Normalizer.normalize(name.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT);
    }
}
