package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlaceType;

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

/**
 * Gợi ý ăn uống cho từng ngày của một phương án, do code chọn, không hỏi AI (TASK-043 §6, OQ-BE-10). Hàm thuần.
 * Mỗi ngày: 2 quán ăn rồi 1 quán cà phê; quán biết chắc không mở giờ ăn xếp cuối. Trong một nhóm: quán phù hợp chưa
 * gợi ý ở ngày trước → mức khớp sở thích → đánh giá → quán không phải chuỗi → gần địa điểm trong ngày → {@code id}.
 */
public final class DiningChoices {

    static final int MAX_CHOICES = 3;
    static final int RESTAURANTS_FIRST = 2;
    static final int MEAL_MINUTES = 60;
    private static final int[][] MEAL_WINDOWS = {{11 * 60, 14 * 60}, {17 * 60, 21 * 60}};
    private static final List<String> CAFE_WORDS = List.of("coffee", "cafe", "ca phe", "caphe", "tra sua",
            "highlands", "starbucks");
    /** Q5: hằng số, thêm chuỗi = sửa danh sách và test. */
    private static final List<String> CHAINS = List.of("kfc", "pizza hut", "the pizza company", "highlands",
            "starbucks", "the coffee house", "baskin", "phuc long", "jollibee", "lotteria", "mcdonald", "popeyes",
            "domino", "burger king", "texas chicken", "katinat", "trung nguyen", "cong ca phe", "gong cha",
            "dairy queen", "subway");

    private DiningChoices() {
    }

    /**
     * Một ngày lịch của phương án.
     *
     * @param date                ngày, {@code null} ⇒ không xét giờ mở cửa
     * @param activityCoordinates toạ độ các địa điểm trong ngày (kể cả địa điểm chèn thêm); rỗng ⇒ không xét khoảng cách
     */
    public record Day(UUID destinationId, LocalDate date, List<Place.Coordinates> activityCoordinates) {

        public Day {
            Objects.requireNonNull(destinationId, "destinationId");
            activityCoordinates = activityCoordinates == null ? List.of()
                    : activityCoordinates.stream().filter(Objects::nonNull).toList();
        }
    }

    /** Theo thứ tự ngày, mỗi ngày theo hạng 1..n, tối đa 3. "Đã gợi ý" tính trong chính lần gọi này. */
    public static List<List<Place>> of(List<Day> days, Collection<Place> places, List<Interest> interests) {
        Set<Interest> wanted = Set.copyOf(interests);
        Map<UUID, Set<UUID>> shown = new HashMap<>();
        List<List<Place>> out = new ArrayList<>();
        for (Day day : days) {
            List<Place> dining = places.stream()
                    .filter(p -> p.type() == PlaceType.DINING && day.destinationId().equals(p.destinationId()))
                    .toList();
            Set<UUID> before = shown.computeIfAbsent(day.destinationId(), d -> new HashSet<>());
            List<Place> picked = pickDay(dining, day, before, wanted);
            picked.forEach(p -> before.add(p.id()));
            out.add(picked);
        }
        return out;
    }

    private static List<Place> pickDay(List<Place> dining, Day day, Set<UUID> shownBefore, Set<Interest> wanted) {
        List<Place> restaurants = ranked(dining, p -> !isCafe(p.name()), day, shownBefore, wanted);
        List<Place> cafes = ranked(dining, p -> isCafe(p.name()), day, shownBefore, wanted);
        Predicate<Place> open = p -> !closedForMeals(p, day.date());
        List<Place> openRestaurants = restaurants.stream().filter(open).toList();
        List<Place> openCafes = cafes.stream().filter(open).toList();

        List<Place> out = new ArrayList<>(openRestaurants.stream().limit(RESTAURANTS_FIRST).toList());
        openCafes.stream().limit(1).forEach(out::add);
        List<Place> rest = new ArrayList<>();
        rest.addAll(openRestaurants);
        rest.addAll(openCafes);
        rest.addAll(restaurants.stream().filter(open.negate()).toList());
        rest.addAll(cafes.stream().filter(open.negate()).toList());
        for (Place p : rest) {
            if (out.size() >= MAX_CHOICES) {
                break;
            }
            if (!out.contains(p)) {
                out.add(p);
            }
        }
        // Quán mở trước quán đóng; cùng nhóm mở/đóng: quán ăn trước cà phê (§6). Sắp xếp ổn định.
        out.sort(Comparator.<Place, Boolean>comparing(p -> closedForMeals(p, day.date()))
                .thenComparing(p -> isCafe(p.name())));
        return List.copyOf(out);
    }

    /** Một nhóm quán (quán ăn hoặc cà phê), xếp theo §6. */
    private static List<Place> ranked(List<Place> dining, Predicate<Place> kind, Day day, Set<UUID> shownBefore,
                                      Set<Interest> wanted) {
        List<Place> group = dining.stream().filter(kind).toList();
        boolean anyMatch = group.stream().anyMatch(p -> matches(p, wanted) > 0);
        Map<UUID, Double> distance = new HashMap<>();
        group.forEach(p -> distance.put(p.id(), distance(p, day)));
        return group.stream()
                .sorted(Comparator.<Place>comparingInt(p -> tier(p, anyMatch, shownBefore, wanted))
                        .thenComparingInt(p -> -matches(p, wanted))
                        .thenComparing(Place::rating, Comparator.nullsLast(Comparator.<BigDecimal>reverseOrder()))
                        .thenComparing(p -> isChain(p.name()))
                        .thenComparingDouble(p -> distance.get(p.id()))
                        .thenComparing(Place::id))
                .toList();
    }

    /** 0 phù hợp chưa gợi ý · 1 phù hợp đã gợi ý · 2 còn lại (TASK-028 §6, giữ theo Q3). */
    private static int tier(Place p, boolean anyMatch, Set<UUID> shownBefore, Set<Interest> wanted) {
        if (anyMatch && matches(p, wanted) == 0) {
            return 2;
        }
        return shownBefore.contains(p.id()) ? 1 : 0;
    }

    /** Đường chim bay ngắn nhất tới một địa điểm trong ngày; ngày không có toạ độ ⇒ 0 cho mọi quán; quán thiếu ⇒ cuối. */
    private static double distance(Place p, Day day) {
        if (day.activityCoordinates().isEmpty()) {
            return 0;
        }
        if (p.coordinates() == null) {
            return Double.POSITIVE_INFINITY;
        }
        DayOrderOptimizer.Point at = point(p.coordinates());
        return day.activityCoordinates().stream().mapToDouble(c -> DayOrderOptimizer.meters(at, point(c))).min()
                .orElse(Double.POSITIVE_INFINITY);
    }

    private static DayOrderOptimizer.Point point(Place.Coordinates c) {
        return new DayOrderOptimizer.Point(c.lat().doubleValue(), c.lng().doubleValue());
    }

    private static int matches(Place place, Set<Interest> wanted) {
        if (place.interestTags() == null) {
            return 0;
        }
        return (int) place.interestTags().stream().distinct().filter(wanted::contains).count();
    }

    /** Quán cà phê theo tên (Q2): chỉ để xếp thứ tự, không trả ra API. */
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
        Place.OpeningHours hours = place.openingHours();
        if (date == null || hours == null) {
            return false;
        }
        if (hours.closedDates() != null && hours.closedDates().contains(date)) {
            return true;
        }
        if (hours.status() != DataStatus.KNOWN || hours.weekly() == null) {
            return false;
        }
        int dow = date.getDayOfWeek().getValue();
        List<Place.DayHours> today = hours.weekly().stream().filter(d -> d.dayOfWeek() == dow).toList();
        if (today.isEmpty()) {
            return false;
        }
        return today.stream().noneMatch(d -> !d.closed() && d.periods() != null
                && d.periods().stream().anyMatch(DiningChoices::coversMeal));
    }

    private static boolean coversMeal(Place.Period p) {
        int open = minutes(p.open());
        int close = minutes(p.close());
        if (close <= open) {
            close += 24 * 60;
        }
        for (int[] w : MEAL_WINDOWS) {
            if (Math.min(close, w[1]) - Math.max(open, w[0]) >= MEAL_MINUTES) {
                return true;
            }
        }
        return false;
    }

    private static int minutes(LocalTime t) {
        return t.getHour() * 60 + t.getMinute();
    }

    /** Quán dùng tính tiền ăn của ngày: quán ăn đầu tiên, không bao giờ quán cà phê; không có ⇒ {@code null} (Q6). */
    public static Place costChoice(List<Place> day) {
        return day.stream().filter(p -> !isCafe(p.name())).findFirst().orElse(null);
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
