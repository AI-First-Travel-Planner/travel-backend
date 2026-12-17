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

    @Test
    void eval04_haNoiTwoDays_threeLodging_threeDiningPerDay_noRepeat() {
        StayChoices.Result r = StayChoices.of(List.of(HA_NOI), List.of(HA_NOI, HA_NOI), places,
                List.of(Interest.FOOD, Interest.CULTURE_HISTORY));

        assertThat(r.lodging()).hasSize(1);
        assertThat(r.lodging().get(0).choices()).hasSize(3)
                .allSatisfy(p -> assertThat(p.type()).isEqualTo(PlaceType.LODGING));
        assertThat(r.diningByDay()).hasSize(2).allSatisfy(day -> assertThat(day).hasSize(3)
                .allSatisfy(p -> assertThat(p.type()).isEqualTo(PlaceType.DINING)));
        Set<UUID> known = new HashSet<>(places.stream().map(Place::id).toList());
        assertThat(r.diningByDay().stream().flatMap(List::stream).map(Place::id)).allMatch(known::contains);
        assertThat(r.diningByDay().get(1)).doesNotContainAnyElementsOf(r.diningByDay().get(0));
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

    /** TASK-043 AC-T043-1, 2, 4, 5b, 6: mỗi điểm đến 3 ngày, mỗi ngày một điểm tham quan. */
    @Test
    void eval04_task043_sixDestinations_threeDays() {
        for (UUID destination : DESTINATIONS.values()) {
            List<Place> ps = all.get(destination);
            List<Place> sights = ps.stream().filter(p -> p.type() == PlaceType.ATTRACTION && p.coordinates() != null)
                    .sorted(Comparator.comparing(Place::id)).limit(3).toList();
            List<DiningChoices.Day> days = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                days.add(new DiningChoices.Day(destination, TUESDAY.plusDays(i), List.of(sights.get(i).coordinates())));
            }
            List<Place> dining = ps.stream().filter(p -> p.type() == PlaceType.DINING).toList();

            List<List<Place>> r = DiningChoices.of(days, ps, INTERESTS);

            Set<UUID> shown = new HashSet<>();
            for (int i = 0; i < 3; i++) {
                LocalDate date = days.get(i).date();
                List<Place> day = r.get(i);
                String where = destination + " ngày " + (i + 1);
                long openRestaurants = dining.stream().filter(p -> !cafe(p) && !closed(p, date)).count();
                assertThat(day).as(where).hasSize(Math.min(3, dining.size()));
                if (openRestaurants > 0) {
                    assertThat(cafe(day.get(0))).as(where + ": hạng 1 là cà phê").isFalse();
                }
                if (openRestaurants >= 2) {
                    assertThat(day.stream().filter(StayChoicesEvalTest::cafe).count()).as(where).isLessThanOrEqualTo(1);
                }
                for (int k = 1; k < day.size(); k++) {
                    Place up = day.get(k - 1);
                    Place down = day.get(k);
                    assertThat(closed(up, date) && !closed(down, date)).as(where + ": quán đóng trên quán mở").isFalse();
                    boolean sameGroup = cafe(up) == cafe(down) && closed(up, date) == closed(down, date)
                            && shown.contains(up.id()) == shown.contains(down.id())
                            && matches(up) == matches(down) && Objects.equals(up.rating(), down.rating());
                    if (sameGroup) {
                        assertThat(DiningChoices.isChain(up.name()) && !DiningChoices.isChain(down.name()))
                                .as(where + ": quán chuỗi " + up.name() + " trên " + down.name()).isFalse();
                    }
                }
                day.forEach(p -> shown.add(p.id()));
            }
        }
    }

    /** TASK-043 AC-T043-4: quán ăn gần điểm tham quan nhất đóng cửa giờ ăn hôm đó ⇒ không ở hạng 1. */
    @Test
    void eval04_task043_nearestRestaurantClosed_notFirst() {
        int cases = 0;
        for (UUID destination : DESTINATIONS.values()) {
            List<Place> ps = all.get(destination);
            List<Place> candidates = ps.stream().filter(p -> p.type() == PlaceType.DINING && p.coordinates() != null
                    && !cafe(p) && !DiningChoices.isChain(p.name())).toList();
            for (Place sight : ps.stream().filter(p -> p.type() == PlaceType.ATTRACTION && p.coordinates() != null)
                    .sorted(Comparator.comparing(Place::id)).toList()) {
                Place nearest = candidates.stream().min(Comparator.comparingDouble(p -> meters(p, sight))).orElseThrow();
                for (int dow = 0; dow < 7; dow++) {
                    LocalDate date = LocalDate.of(2026, 12, 7).plusDays(dow);
                    if (!closed(nearest, date)) {
                        continue;
                    }
                    List<Place> ignoringHours = DiningChoices.of(List.of(new DiningChoices.Day(destination, null,
                            List.of(sight.coordinates()))), ps, INTERESTS).get(0);
                    List<Place> real = DiningChoices.of(List.of(new DiningChoices.Day(destination, date,
                            List.of(sight.coordinates()))), ps, INTERESTS).get(0);
                    String where = sight.name() + " " + date + " gần nhất " + nearest.name();
                    assertThat(ignoringHours.get(0)).as(where).isEqualTo(nearest);
                    assertThat(real.get(0)).as(where).isNotEqualTo(nearest);
                    assertThat(real).as(where).isNotEqualTo(ignoringHours);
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
