package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.application.PlaceFile;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EVAL-04 (TASK-028 §10, TASK-043 §10, rule 07) — tất định, dữ liệu thật {@code data/places/*.json}: chuyến Hà Nội 2
 * ngày có đủ 3 nơi ở, mỗi ngày 3 nơi ăn của Hà Nội, hai ngày không trùng quán khi dữ liệu đủ; mỗi điểm đến 3 ngày,
 * gợi ý ăn uống theo quy tắc TASK-043 (quán ăn trước cà phê, quán mở giờ ăn trước, quán chuỗi sau).
 */
class StayChoicesEvalTest {

    static final UUID HA_NOI = UUID.fromString("01900000-0000-7000-8000-000000000001");
    /** Mã tệp → id điểm đến (migration V5). */
    static final Map<String, UUID> DESTINATIONS = new LinkedHashMap<>();
    static List<Place> places;
    static Map<UUID, List<Place>> all = new LinkedHashMap<>();

    static {
        String[] codes = {"ha_noi", "da_nang", "hoi_an", "da_lat", "tp_hcm", "vung_tau"};
        for (int i = 0; i < codes.length; i++) {
            DESTINATIONS.put(codes[i], UUID.fromString("01900000-0000-7000-8000-00000000000" + (i + 1)));
        }
    }

    @BeforeAll
    static void load() throws Exception {
        for (Map.Entry<String, UUID> d : DESTINATIONS.entrySet()) {
            try (InputStream in = Files.newInputStream(Path.of("data/places/" + d.getKey() + ".json"))) {
                all.put(d.getValue(), PlaceFile.read(in).places().stream().map(e -> toPlace(e, d.getValue()))
                        .toList());
            }
        }
        places = all.get(HA_NOI);
    }

    /** Nạp đủ toạ độ và giờ mở cửa (TASK-043 EVAL-04). */
    static Place toPlace(PlaceFile.Entry e, UUID destination) {
        UUID id = UUID.nameUUIDFromBytes(e.sourceRef().getBytes(StandardCharsets.UTF_8));
        List<Interest> tags = e.interestTags() == null ? List.of()
                : e.interestTags().stream().map(t -> Interest.valueOf(t.toUpperCase(Locale.ROOT))).toList();
        Place.Coordinates at = e.coordinates() == null ? null
                : new Place.Coordinates(e.coordinates().lat(), e.coordinates().lng());
        return new Place(id, destination, PlaceType.valueOf(e.type().toUpperCase(Locale.ROOT)), e.name(), at, tags,
                e.dishes(), hours(e.openingHours()), null, null, null, null, null, "eval", Instant.EPOCH);
    }

    static Place.OpeningHours hours(PlaceFile.OpeningHours oh) {
        if (oh == null) {
            return null;
        }
        List<Place.DayHours> weekly = oh.weekly().stream()
                .map(d -> new Place.DayHours(d.dayOfWeek(), Boolean.TRUE.equals(d.isClosed()),
                        d.periods() == null ? List.of() : d.periods().stream()
                                .map(p -> new Place.Period(LocalTime.parse(p.open()), LocalTime.parse(p.close())))
                                .toList()))
                .toList();
        List<LocalDate> closed = oh.closedDates() == null ? List.of()
                : oh.closedDates().stream().map(LocalDate::parse).toList();
        return new Place.OpeningHours(Place.DataStatus.KNOWN, weekly, closed, "eval", Instant.EPOCH);
    }

    static List<DiningChoices.Choice> of(List<DiningChoices.Choice> day, DiningChoices.Meal meal) {
        return day.stream().filter(c -> c.meal() == meal).toList();
    }

    /** TASK-080 AC: đủ quán ⇒ trưa 2, tối 2, cà phê 3; đang chọn 1, 1, 2; quán ăn ngày 2 không lặp ngày 1. */
    @Test
    void eval04_haNoiTwoDays_threeLodging_lunchDinnerCafePerDay_noRepeat() {
        StayChoices.Result r = StayChoices.of(List.of(HA_NOI), List.of(HA_NOI, HA_NOI), places,
                List.of(Interest.FOOD, Interest.CULTURE_HISTORY));

        assertThat(r.lodging()).hasSize(1);
        assertThat(r.lodging().get(0).choices()).hasSize(3)
                .allSatisfy(p -> assertThat(p.type()).isEqualTo(PlaceType.LODGING));
        assertThat(r.diningByDay()).hasSize(2);
        for (List<DiningChoices.Choice> day : r.diningByDay()) {
            assertThat(of(day, DiningChoices.Meal.LUNCH)).hasSize(2);
            assertThat(of(day, DiningChoices.Meal.DINNER)).hasSize(2);
            assertThat(of(day, DiningChoices.Meal.CAFE)).hasSize(3);
            assertThat(day.stream().filter(DiningChoices.Choice::selected).map(DiningChoices.Choice::meal))
                    .containsExactly(DiningChoices.Meal.LUNCH, DiningChoices.Meal.DINNER, DiningChoices.Meal.CAFE,
                            DiningChoices.Meal.CAFE);
            assertThat(day.stream().map(c -> c.place().id()).distinct().count()).isEqualTo(day.size());
        }
        Set<UUID> known = new HashSet<>(places.stream().map(Place::id).toList());
        assertThat(r.diningByDay().stream().flatMap(List::stream).map(c -> c.place().id())).allMatch(known::contains);
        assertThat(restaurants(r.diningByDay().get(1))).doesNotContainAnyElementsOf(restaurants(r.diningByDay().get(0)));
    }

    static List<UUID> restaurants(List<DiningChoices.Choice> day) {
        return day.stream().filter(c -> c.meal() != DiningChoices.Meal.CAFE).map(c -> c.place().id()).toList();
    }

    static final LocalDate TUESDAY = LocalDate.of(2026, 12, 8);
    static final List<Interest> INTERESTS = List.of(Interest.FOOD, Interest.CULTURE_HISTORY);

    static boolean cafe(Place p) {
        return DiningChoices.isCafe(p.name());
    }

    static boolean closed(Place p, LocalDate date) {
        return DiningChoices.closedForMeals(p, date);
    }

    static long matches(Place p) {
        return p.interestTags().stream().distinct().filter(INTERESTS::contains).count();
    }

    static final int[] LUNCH = {11 * 60, 14 * 60};
    static final int[] DINNER = {17 * 60, 21 * 60};

    /**
     * TASK-080 TC-09: mỗi điểm đến 3 ngày; không quán nào đóng cửa đúng bữa khi còn quán khác; quán ăn không nằm ở
     * chỗ cà phê và ngược lại; một quán không lặp trong ngày; số dòng, số đang chọn đúng.
     */
    @Test
    void eval04_task080_sixDestinations_threeDays_noClosedMealWhenOthersOpen() {
        for (UUID destination : DESTINATIONS.values()) {
            List<Place> ps = all.get(destination);
            List<Place> sights = ps.stream().filter(p -> p.type() == PlaceType.ATTRACTION && p.coordinates() != null)
                    .sorted(Comparator.comparing(Place::id)).limit(3).toList();
            List<DiningChoices.Day> days = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                days.add(DiningChoices.Day.of(destination, TUESDAY.plusDays(i), List.of(sights.get(i).coordinates())));
            }
            List<Place> restaurants = ps.stream().filter(p -> p.type() == PlaceType.DINING && !cafe(p)).toList();

            List<List<DiningChoices.Choice>> r = DiningChoices.of(days, ps, INTERESTS);

            for (int i = 0; i < 3; i++) {
                LocalDate date = days.get(i).date();
                List<DiningChoices.Choice> day = r.get(i);
                String where = destination + " ngày " + (i + 1);
                assertThat(day.stream().map(c -> c.place().id()).distinct().count()).as(where).isEqualTo(day.size());
                assertThat(of(day, DiningChoices.Meal.LUNCH)).as(where).hasSizeBetween(1, 2)
                        .allSatisfy(c -> assertThat(cafe(c.place())).isFalse());
                assertThat(of(day, DiningChoices.Meal.DINNER)).as(where).hasSizeBetween(1, 2)
                        .allSatisfy(c -> assertThat(cafe(c.place())).isFalse());
                assertThat(of(day, DiningChoices.Meal.CAFE)).as(where).hasSizeBetween(1, 3)
                        .allSatisfy(c -> assertThat(cafe(c.place())).isTrue());
                checkMeal(day, DiningChoices.Meal.LUNCH, LUNCH, restaurants, date, where);
                checkMeal(day, DiningChoices.Meal.DINNER, DINNER, restaurants, date, where);
            }
        }
    }

    /** Quán đang chọn của bữa đóng đúng bữa ⇒ không còn quán ăn nào khác mở bữa đó mà chưa dùng trong ngày. */
    private static void checkMeal(List<DiningChoices.Choice> day, DiningChoices.Meal meal, int[] window,
                                  List<Place> restaurants, LocalDate date, String where) {
        Place selected = DiningChoices.selected(day, meal);
        if (selected == null || !DiningChoices.closedAt(selected, date, window)) {
            return;
        }
        Set<UUID> used = new HashSet<>(day.stream().map(c -> c.place().id()).toList());
        assertThat(restaurants.stream().filter(p -> !used.contains(p.id()))
                .filter(p -> !DiningChoices.closedAt(p, date, window)).toList())
                .as(where + ": " + meal + " " + selected.name() + " đóng đúng bữa khi còn quán khác").isEmpty();
    }

    /** TASK-043 AC-T043-4, TASK-080: quán ăn gần điểm tham quan nhất đóng giờ trưa hôm đó ⇒ không là quán trưa. */
    @Test
    void eval04_task043_nearestRestaurantClosed_notFirst() {
        int cases = 0;
        for (UUID destination : DESTINATIONS.values()) {
            List<Place> ps = all.get(destination);
            List<Place> candidates = ps.stream().filter(p -> p.type() == PlaceType.DINING && p.coordinates() != null
                    && !cafe(p) && !DiningChoices.isChain(p.name())
                    && !DiningChoices.isVegetarian(p.name())).toList();
            for (Place sight : ps.stream().filter(p -> p.type() == PlaceType.ATTRACTION && p.coordinates() != null)
                    .sorted(Comparator.comparing(Place::id)).toList()) {
                Place nearest = candidates.stream().min(Comparator.comparingDouble(p -> meters(p, sight))).orElseThrow();
                for (int dow = 0; dow < 7; dow++) {
                    LocalDate date = LocalDate.of(2026, 12, 7).plusDays(dow);
                    if (!DiningChoices.closedAt(nearest, date, LUNCH)) {
                        continue;
                    }
                    Place ignoringHours = DiningChoices.selected(DiningChoices.of(List.of(DiningChoices.Day.of(
                            destination, null, List.of(sight.coordinates()))), ps, INTERESTS).get(0),
                            DiningChoices.Meal.LUNCH);
                    Place real = DiningChoices.selected(DiningChoices.of(List.of(DiningChoices.Day.of(destination,
                            date, List.of(sight.coordinates()))), ps, INTERESTS).get(0), DiningChoices.Meal.LUNCH);
                    String where = sight.name() + " " + date + " gần nhất " + nearest.name();
                    assertThat(ignoringHours).as(where).isEqualTo(nearest);
                    assertThat(real).as(where).isNotEqualTo(nearest);
                    cases++;
                }
            }
        }
        assertThat(cases).as("dữ liệu có ca quán gần nhất đóng cửa").isPositive();
    }

    static double meters(Place a, Place b) {
        return DayOrderOptimizer.meters(point(a), point(b));
    }

    static DayOrderOptimizer.Point point(Place p) {
        return new DayOrderOptimizer.Point(p.coordinates().lat().doubleValue(), p.coordinates().lng().doubleValue());
    }
}
