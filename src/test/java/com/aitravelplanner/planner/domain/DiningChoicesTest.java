package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.Coordinates;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.DayHours;
import com.aitravelplanner.place.domain.Place.OpeningHours;
import com.aitravelplanner.place.domain.Place.PlaceType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-043 §6, §10 TC-1 → TC-9c · chọn 3 gợi ý ăn uống cho một ngày của phương án. */
class DiningChoicesTest {

    static final UUID X = UUID.fromString("01900000-0000-7000-8000-000000000002");
    /** Thứ Ba. */
    static final LocalDate TUESDAY = LocalDate.of(2026, 12, 8);
    static final Coordinates SPOT = coord(16.0, 108.2);

    static Coordinates coord(double lat, double lng) {
        return new Coordinates(BigDecimal.valueOf(lat), BigDecimal.valueOf(lng));
    }

    /** Cách {@link #SPOT} khoảng {@code meters} về phía bắc. */
    static Coordinates north(int meters) {
        return coord(16.0 + meters / 111_195.0, 108.2);
    }

    static Place dining(int n, String name, Coordinates at, OpeningHours hours, Interest... tags) {
        UUID id = UUID.fromString(String.format("01900000-0000-7000-8000-%012d", n));
        return new Place(id, X, PlaceType.DINING, name, at, List.of(tags), null, hours, null, null, null, null, null,
                "test", Instant.EPOCH);
    }

    static Place dining(int n, String name) {
        return dining(n, name, null, null);
    }

    static OpeningHours everyDay(String open, String close) {
        return new OpeningHours(DataStatus.KNOWN, IntStream.rangeClosed(1, 7)
                .mapToObj(d -> new DayHours(d, false, List.of(new Place.Period(LocalTime.parse(open),
                        LocalTime.parse(close)))))
                .toList(), List.of(), "test", Instant.EPOCH);
    }

    /** Mở 07:00–21:00, trừ thứ Ba đóng cả ngày. */
    static OpeningHours closedTuesday() {
        return new OpeningHours(DataStatus.KNOWN, IntStream.rangeClosed(1, 7)
                .mapToObj(d -> d == 2 ? new DayHours(d, true, List.of())
                        : new DayHours(d, false, List.of(new Place.Period(LocalTime.of(7, 0), LocalTime.of(21, 0)))))
                .toList(), List.of(), "test", Instant.EPOCH);
    }

    static DiningChoices.Day day(Coordinates... activities) {
        return new DiningChoices.Day(X, TUESDAY, List.of(activities));
    }

    static List<String> pick(List<Place> places, List<Interest> interests, DiningChoices.Day... days) {
        return DiningChoices.of(List.of(days), places, interests).get(0).stream().map(Place::name).toList();
    }

    static List<String> pick(List<Place> places) {
        return pick(places, List.of(), day(SPOT));
    }

    @Test
    void tc1_restaurantsFirst_oneCafeThird() {
        List<Place> places = List.of(dining(1, "Cà phê K1"), dining(2, "A1"), dining(3, "A2"), dining(4, "A3"));

        assertThat(pick(places)).containsExactly("A1", "A2", "Cà phê K1");
    }

    @Test
    void tc2_fewRestaurants_fillWithMoreCafes() {
        List<Place> places = List.of(dining(1, "Cà phê K1"), dining(2, "Coffee K2"), dining(3, "Cafe K3"),
                dining(4, "A1"));

        assertThat(pick(places)).containsExactly("A1", "Cà phê K1", "Coffee K2");
    }

    @Test
    void tc3_onlyCafes() {
        List<Place> places = List.of(dining(1, "Cà phê K1"), dining(2, "Coffee K2"), dining(3, "Cafe K3"));

        assertThat(pick(places)).containsExactly("Cà phê K1", "Coffee K2", "Cafe K3");
    }

    @Test
    void tc4_nearerToDayActivityFirst() {
        List<Place> places = List.of(dining(1, "A1", north(5000), null), dining(2, "A2", north(300), null),
                dining(3, "A3", north(1000), null));

        assertThat(pick(places)).containsExactly("A2", "A3", "A1");
    }

    @Test
    void distance_isToNearestActivityOfTheDay() {
        Coordinates far = coord(16.1, 108.2);
        List<Place> places = List.of(dining(1, "A1", north(800), null),
                dining(2, "A2", coord(16.1 + 200 / 111_195.0, 108.2), null), dining(3, "A3", north(3000), null));

        assertThat(pick(places, List.of(), day(SPOT, far))).containsExactly("A2", "A1", "A3");
    }

    @Test
    void tc5_nearestClosedThatDay_notPicked() {
        List<Place> places = List.of(dining(1, "A1", north(100), closedTuesday()),
                dining(2, "A2", north(900), null), dining(3, "A3", north(400), null), dining(4, "A4", north(600), null));

        assertThat(pick(places)).containsExactly("A3", "A4", "A2");
    }

    @Test
    void tc6_mealWindow_atLeast60ContiguousMinutes() {
        Place a1 = dining(1, "A1", null, everyDay("06:00", "10:30"));
        Place a2 = dining(2, "A2", null, everyDay("11:00", "12:00"));
        Place a3 = dining(3, "A3", null, everyDay("17:30", "22:00"));
        Place a4 = dining(4, "A4", null, null);

        assertThat(DiningChoices.closedForMeals(a1, TUESDAY)).isTrue();
        assertThat(DiningChoices.closedForMeals(a2, TUESDAY)).isFalse();
        assertThat(DiningChoices.closedForMeals(a3, TUESDAY)).isFalse();
        assertThat(DiningChoices.closedForMeals(a4, TUESDAY)).isFalse();
        assertThat(DiningChoices.closedForMeals(dining(5, "A5", null, everyDay("13:30", "18:00")), TUESDAY))
                .as("30 phút trưa + 60 phút tối liền nhau ⇒ mở").isFalse();
        assertThat(DiningChoices.closedForMeals(dining(6, "A6", null, everyDay("13:30", "17:50")), TUESDAY))
                .as("30 + 50 phút, không khung nào đủ 60").isTrue();
        assertThat(pick(List.of(a1, a2, a3, a4))).containsExactly("A2", "A3", "A4");
    }

    @Test
    void closedDate_countsAsClosed() {
        OpeningHours hours = new OpeningHours(DataStatus.KNOWN, everyDay("07:00", "22:00").weekly(),
                List.of(TUESDAY), "test", Instant.EPOCH);

        assertThat(DiningChoices.closedForMeals(dining(1, "A1", null, hours), TUESDAY)).isTrue();
        assertThat(DiningChoices.closedForMeals(dining(1, "A1", null, hours), TUESDAY.plusDays(1))).isFalse();
    }

    @Test
    void ac4_closedPlace_onlyWhenNotEnoughOthers_andCafeOpenBeatsClosedRestaurants() {
        List<Place> places = List.of(dining(1, "A1", null, closedTuesday()), dining(2, "A2", null, closedTuesday()),
                dining(3, "Cà phê K1"));

        assertThat(pick(places)).containsExactly("Cà phê K1", "A1", "A2");
    }

    @Test
    void tc7_laterDay_prefersPlacesNotShownBefore() {
        List<Place> places = IntStream.rangeClosed(1, 5).mapToObj(i -> dining(i, "A" + i)).toList();

        List<List<Place>> r = DiningChoices.of(List.of(day(SPOT), new DiningChoices.Day(X, TUESDAY.plusDays(1),
                List.of(SPOT))), places, List.of());

        assertThat(r.get(0)).extracting(Place::name).containsExactly("A1", "A2", "A3");
        assertThat(r.get(1)).extracting(Place::name).containsExactly("A4", "A5", "A1");
    }

    @Test
    void tc8_noActivities_noCoordinates_byIdWithoutError() {
        List<Place> places = List.of(dining(3, "A3", north(100), null), dining(1, "A1"), dining(2, "A2"));

        assertThat(pick(places, List.of(), new DiningChoices.Day(X, TUESDAY, List.of())))
                .containsExactly("A1", "A2", "A3");
        assertThat(pick(places, List.of(), new DiningChoices.Day(X, null, List.of())))
                .containsExactly("A1", "A2", "A3");
    }

    @Test
    void missingCoordinates_afterPlacesWithCoordinates() {
        List<Place> places = List.of(dining(1, "A1"), dining(2, "A2", north(4000), null), dining(3, "A3"));

        assertThat(pick(places)).containsExactly("A2", "A1", "A3");
    }

    @Test
    void tc9b_chainAfterIndependent_evenWhenNearer() {
        List<Place> places = List.of(dining(1, "KFC Lê Duẩn", north(300), null), dining(2, "A2", north(1000), null),
                dining(3, "A3", north(2000), null));

        assertThat(pick(places)).containsExactly("A2", "A3", "KFC Lê Duẩn");
    }

    @Test
    void tc9c_interestBeforeChain() {
        List<Place> places = List.of(dining(1, "A1"), dining(2, "A2"), dining(3, "Cà phê K2", north(100), null),
                dining(4, "Highlands Coffee", north(2000), null, Interest.PHOTOGRAPHY));

        assertThat(pick(places, List.of(Interest.PHOTOGRAPHY), day(SPOT)))
                .containsExactly("A1", "A2", "Highlands Coffee");
    }

    @Test
    void interestThenRatingBeforeChainAndDistance() {
        Place rated = new Place(UUID.fromString("01900000-0000-7000-8000-000000000009"), X, PlaceType.DINING,
                "A9", north(3000), List.of(), null, null, null, null, new BigDecimal("4.5"), null, null, "test",
                Instant.EPOCH);
        List<Place> places = List.of(dining(1, "A1", north(100), null), dining(2, "A2", north(5000), null,
                Interest.FOOD), rated);

        assertThat(pick(places, List.of(Interest.FOOD), day(SPOT))).containsExactly("A2", "A9", "A1");
    }

    @Test
    void tc9_cafeByName() {
        assertThat(DiningChoices.isCafe("Cà phê Cosa Nostra")).isTrue();
        assertThat(DiningChoices.isCafe("Maison du Café")).isTrue();
        assertThat(DiningChoices.isCafe("Highlands Bưu Điện")).isTrue();
        assertThat(DiningChoices.isCafe("Trà Sữa Tocotoco")).isTrue();
        assertThat(DiningChoices.isCafe("Tiệm nướng Trạm Dừng Chill")).isFalse();
        assertThat(DiningChoices.isCafe("Bánh Mì Xanh – Trần Hưng Đạo")).isFalse();
        assertThat(DiningChoices.isCafe(null)).isFalse();
    }

    @Test
    void chainByName() {
        assertThat(DiningChoices.isChain("KFC Lê Duẩn")).isTrue();
        assertThat(DiningChoices.isChain("Phúc Long Coffee & Tea")).isTrue();
        assertThat(DiningChoices.isChain("The Pizza Company")).isTrue();
        assertThat(DiningChoices.isChain("Cộng Cà Phê")).isTrue();
        assertThat(DiningChoices.isChain("Bánh Mì Phượng")).isFalse();
        assertThat(DiningChoices.isChain(null)).isFalse();
    }

    @Test
    void costChoice_firstRestaurant_neverCafe() {
        Place k1 = dining(1, "Cà phê K1");
        Place a1 = dining(2, "A1");
        Place a2 = dining(3, "A2");

        assertThat(DiningChoices.costChoice(List.of(k1, a1, a2))).isEqualTo(a1);
        assertThat(DiningChoices.costChoice(List.of(a2, a1, k1))).isEqualTo(a2);
        assertThat(DiningChoices.costChoice(List.of(k1, dining(4, "Coffee K2")))).isNull();
        assertThat(DiningChoices.costChoice(List.of())).isNull();
    }

    @Test
    void otherDestinationAndTypes_ignored() {
        UUID other = UUID.fromString("01900000-0000-7000-8000-000000000003");
        Place foreign = new Place(UUID.fromString("01900000-0000-7000-8000-000000000001"), other, PlaceType.DINING,
                "B1", null, List.of(), null, null, null, null, null, null, null, "test", Instant.EPOCH);
        Place attraction = new Place(UUID.fromString("01900000-0000-7000-8000-000000000002"), X,
                PlaceType.ATTRACTION, "T1", null, List.of(), null, null, null, null, null, null, null, "test",
                Instant.EPOCH);

        assertThat(pick(List.of(foreign, attraction, dining(5, "A5")))).containsExactly("A5");
    }

    @Test
    void deterministic() {
        List<Place> places = List.of(dining(1, "Cà phê K1", north(50), null), dining(2, "A2", north(900), null),
                dining(3, "A3", north(400), closedTuesday()), dining(4, "KFC", north(10), null),
                dining(5, "A5", north(700), null));

        assertThat(pick(places)).isEqualTo(pick(places.reversed()));
    }
}
