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
import com.aitravelplanner.costing.domain.MealSlots;
import com.aitravelplanner.planner.domain.DiningChoices.Choice;
import com.aitravelplanner.planner.domain.DiningChoices.Meal;
import com.aitravelplanner.planner.domain.DiningChoices.Stop;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-080 §6, §10 TC-01 → TC-04 (và luật xếp hạng giữ từ TASK-043) · trưa, tối, cà phê cho một ngày. */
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
        return DiningChoices.Day.of(X, TUESDAY, List.of(activities));
    }

    /** Mỗi dòng "bữa:tên", thêm "*" khi đang chọn; theo thứ tự trả về. */
    static List<String> rows(List<Choice> day) {
        return day.stream().map(c -> c.meal().value().charAt(0) + ":" + c.place().name() + (c.selected() ? "*" : ""))
                .toList();
    }

    static List<String> pick(List<Place> places, List<Interest> interests, DiningChoices.Day... days) {
        return rows(DiningChoices.of(List.of(days), places, interests).get(0));
    }

    static List<String> pick(List<Place> places) {
        return pick(places, List.of(), day(SPOT));
    }

    static Stop stop(Coordinates at, String from, String to) {
        return new Stop(at, LocalTime.parse(from), LocalTime.parse(to));
    }

    /** TC-01: A chỉ mở trưa, B chỉ mở tối ⇒ A trưa, B tối; 2/2/3 dòng, đang chọn 1/1/2. */
    @Test
    void tc01_lunchOnlyAndDinnerOnly_toTheirMeals_rowCounts() {
        List<Place> places = List.of(dining(1, "A", null, everyDay("10:00", "14:30")),
                dining(2, "B", null, everyDay("17:00", "22:00")), dining(3, "C"), dining(4, "D"),
                dining(5, "Cà phê K1"), dining(6, "Cà phê K2"), dining(7, "Cà phê K3"), dining(8, "Cà phê K4"));

        assertThat(pick(places, List.of(), new DiningChoices.Day(X, TUESDAY, List.of(), MealSlots.ALL)))
                .containsExactly("l:A*", "l:C", "d:B*", "d:D", "c:Cà phê K1*", "c:Cà phê K2*", "c:Cà phê K3");
    }

    /** TC-02: một quán ăn, không có cà phê ⇒ không lặp cho đủ; quán chưa biết giờ vẫn được chọn. */
    @Test
    void tc02_fewPlaces_noRepeat_unknownHoursStillPicked() {
        assertThat(pick(List.of(dining(1, "A1")))).containsExactly("l:A1*");
        assertThat(pick(List.of(dining(1, "A1"), dining(2, "A2"), dining(3, "A3"))))
                .containsExactly("l:A1*", "l:A3", "d:A2*");
        assertThat(pick(List.of(dining(1, "Cà phê K1")))).containsExactly("c:Cà phê K1*");
    }

    /** TC-03: quán trưa gần nơi trước và sau giờ trưa; quán tối gần nơi cuối ngày. */
    @Test
    void tc03_lunchNearMiddayStops_dinnerNearLastStop() {
        Coordinates far = coord(16.1, 108.2);
        List<Place> places = List.of(dining(1, "Gần cuối ngày", coord(16.1 + 200 / 111_195.0, 108.2), null),
                dining(2, "Gần buổi sáng", north(200), null));
        DiningChoices.Day day = new DiningChoices.Day(X, TUESDAY, List.of(stop(SPOT, "08:00", "11:00"),
                stop(north(1000), "12:30", "16:00"), stop(far, "17:00", "19:00")), MealSlots.ALL);

        assertThat(pick(places, List.of(), day)).containsExactly("l:Gần buổi sáng*", "d:Gần cuối ngày*");
    }

    /** TC-04: bữa ngoài giờ của ngày ⇒ không có dòng. */
    @Test
    void tc04_mealOutsideDay_noRows() {
        List<Place> places = List.of(dining(1, "A1"), dining(2, "A2"), dining(3, "Cà phê K1"));

        assertThat(pick(places, List.of(), new DiningChoices.Day(X, TUESDAY, List.of(),
                MealSlots.of(1, 2, LocalTime.of(15, 0), null)))).containsExactly("d:A1*", "d:A2", "c:Cà phê K1*");
        assertThat(pick(places, List.of(), new DiningChoices.Day(X, TUESDAY, List.of(),
                MealSlots.of(2, 2, null, LocalTime.of(15, 0))))).containsExactly("l:A1*", "l:A2", "c:Cà phê K1*");
        assertThat(pick(places, List.of(), new DiningChoices.Day(X, TUESDAY, List.of(),
                MealSlots.of(2, 2, null, LocalTime.of(7, 0))))).isEmpty();
    }

    @Test
    void nearerToDayActivityFirst() {
        List<Place> places = List.of(dining(1, "A1", north(5000), null), dining(2, "A2", north(300), null),
                dining(3, "A3", north(1000), null));

        assertThat(pick(places)).containsExactly("l:A2*", "l:A1", "d:A3*");
    }

    @Test
    void closedThatDay_onlyWhenNoOther() {
        List<Place> places = List.of(dining(1, "A1", north(100), closedTuesday()),
                dining(2, "A2", north(900), null), dining(3, "A3", north(400), null));

        assertThat(pick(places)).containsExactly("l:A3*", "l:A1", "d:A2*");
    }

    @Test
    void cafeClosedAllDay_last_cafeOpenOnlyMorning_stillFine() {
        List<Place> places = List.of(dining(1, "Cà phê K1", null, closedTuesday()),
                dining(2, "Cà phê K2", null, everyDay("06:00", "10:00")), dining(3, "Cà phê K3"),
                dining(4, "Cà phê K4"));

        assertThat(pick(places)).containsExactly("c:Cà phê K2*", "c:Cà phê K3*", "c:Cà phê K4");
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
    }

    @Test
    void closedDate_countsAsClosed() {
        OpeningHours hours = new OpeningHours(DataStatus.KNOWN, everyDay("07:00", "22:00").weekly(),
                List.of(TUESDAY), "test", Instant.EPOCH);

        assertThat(DiningChoices.closedForMeals(dining(1, "A1", null, hours), TUESDAY)).isTrue();
        assertThat(DiningChoices.closedForMeals(dining(1, "A1", null, hours), TUESDAY.plusDays(1))).isFalse();
    }

    @Test
    void laterDay_prefersPlacesNotShownBefore() {
        List<Place> places = IntStream.rangeClosed(1, 6).mapToObj(i -> dining(i, "A" + i)).toList();

        List<List<Choice>> r = DiningChoices.of(List.of(day(SPOT), DiningChoices.Day.of(X, TUESDAY.plusDays(1),
                List.of(SPOT))), places, List.of());

        assertThat(rows(r.get(0))).containsExactly("l:A1*", "l:A3", "d:A2*", "d:A4");
        assertThat(rows(r.get(1))).containsExactly("l:A5*", "l:A1", "d:A6*", "d:A2");
    }

    @Test
    void noActivities_noCoordinates_byIdWithoutError() {
        List<Place> places = List.of(dining(3, "A3", north(100), null), dining(1, "A1"), dining(2, "A2"));

        assertThat(pick(places, List.of(), DiningChoices.Day.of(X, TUESDAY, List.of())))
                .containsExactly("l:A1*", "l:A3", "d:A2*");
        assertThat(pick(places, List.of(), DiningChoices.Day.of(X, null, List.of())))
                .containsExactly("l:A1*", "l:A3", "d:A2*");
    }

    @Test
    void chainAfterIndependent_evenWhenNearer() {
        List<Place> places = List.of(dining(1, "KFC Lê Duẩn", north(300), null), dining(2, "A2", north(1000), null),
                dining(3, "A3", north(2000), null));

        assertThat(pick(places)).containsExactly("l:A2*", "l:KFC Lê Duẩn", "d:A3*");
    }

    @Test
    void interestBeforeChain() {
        List<Place> places = List.of(dining(3, "Cà phê K2", north(100), null),
                dining(4, "Highlands Coffee", north(2000), null, Interest.PHOTOGRAPHY), dining(5, "Cà phê K3"));

        assertThat(pick(places, List.of(Interest.PHOTOGRAPHY), day(SPOT)))
                .containsExactly("c:Highlands Coffee*", "c:Cà phê K2*", "c:Cà phê K3");
    }

    @Test
    void interestThenRatingBeforeChainAndDistance() {
        Place rated = new Place(UUID.fromString("01900000-0000-7000-8000-000000000009"), X, PlaceType.DINING,
                "A9", north(3000), List.of(), null, null, null, null, new BigDecimal("4.5"), null, null, "test",
                Instant.EPOCH);
        List<Place> places = List.of(dining(1, "A1", north(100), null), dining(2, "A2", north(5000), null,
                Interest.FOOD), rated);

        assertThat(pick(places, List.of(Interest.FOOD), day(SPOT))).containsExactly("l:A2*", "l:A1", "d:A9*");
    }

    @Test
    void cafeByName() {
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

    /** Tính tiền: quán trưa, tối đang chọn; không bao giờ cà phê. */
    @Test
    void selectedAndUsedForCost() {
        List<Choice> day = DiningChoices.of(List.of(day(SPOT)), List.of(dining(1, "A1"), dining(2, "A2"),
                dining(3, "A3"), dining(4, "Cà phê K1")), List.of()).get(0);

        assertThat(DiningChoices.selected(day, Meal.LUNCH).name()).isEqualTo("A1");
        assertThat(DiningChoices.selected(day, Meal.DINNER).name()).isEqualTo("A2");
        assertThat(day.stream().filter(Choice::usedForCost).map(c -> c.place().name())).containsExactly("A1", "A2");
        assertThat(DiningChoices.selected(List.of(), Meal.LUNCH)).isNull();
    }

    @Test
    void otherDestinationAndTypes_ignored() {
        UUID other = UUID.fromString("01900000-0000-7000-8000-000000000003");
        Place foreign = new Place(UUID.fromString("01900000-0000-7000-8000-000000000001"), other, PlaceType.DINING,
                "B1", null, List.of(), null, null, null, null, null, null, null, "test", Instant.EPOCH);
        Place attraction = new Place(UUID.fromString("01900000-0000-7000-8000-000000000002"), X,
                PlaceType.ATTRACTION, "T1", null, List.of(), null, null, null, null, null, null, null, "test",
                Instant.EPOCH);

        assertThat(pick(List.of(foreign, attraction, dining(5, "A5")))).containsExactly("l:A5*");
    }

    @Test
    void deterministic() {
        List<Place> places = List.of(dining(1, "Cà phê K1", north(50), null), dining(2, "A2", north(900), null),
                dining(3, "A3", north(400), closedTuesday()), dining(4, "KFC", north(10), null),
                dining(5, "A5", north(700), null));

        assertThat(pick(places)).isEqualTo(pick(places.reversed()));
    }
}
