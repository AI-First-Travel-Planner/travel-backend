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
import java.text.Normalizer;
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

    /** TASK-141: quán có giá/người (đ) khi {@code vnd} khác {@code null}, loại quán, đánh giá. */
    static Place dining(int n, String name, Coordinates at, Long vnd, Place.DiningCategory category, String rating,
                        Interest... tags) {
        return dining(n, name, at, vnd, Place.PriceUnit.PER_PERSON, category, rating, null, tags);
    }

    static Place dining(int n, String name, Coordinates at, Long vnd, Place.PriceUnit unit,
                        Place.DiningCategory category, String rating, OpeningHours hours, Interest... tags) {
        Place.PlacePrice price = vnd == null ? null
                : new Place.PlacePrice(vnd, DataStatus.KNOWN, unit, true, "test", Instant.EPOCH);
        return new Place(UUID.fromString(String.format("01900000-0000-7000-8000-%012d", n)), X, PlaceType.DINING, name,
                at, List.of(tags), null, hours, null, price, rating == null ? null : new BigDecimal(rating), null, null,
                "test", Instant.EPOCH, null, null, null, category, null);
    }

    /** TASK-141 TC-01: có giá trước, kể cả khi quán thiếu giá có đánh giá cao, khớp nhiều sở thích hơn và gần hơn. */
    @Test
    void task141_tc01_pricedBeforeRatingInterestAndDistance() {
        List<Place> places = List.of(dining(1, "A1", north(100), null, null, "5.0", Interest.FOOD, Interest.NATURE),
                dining(2, "A2", north(2000), 50_000L, null, null, Interest.FOOD),
                dining(3, "A3", north(1000), 90_000L, null, null, Interest.FOOD));

        assertThat(pick(places, List.of(Interest.FOOD, Interest.NATURE), day(SPOT)))
                .containsExactly("l:A3*", "l:A1", "d:A2*");
    }

    /** TASK-141 TC-02: mọi quán thiếu giá ⇒ vẫn chọn, theo thứ tự còn lại; giá 0 đồng là đã biết giá. */
    @Test
    void task141_tc02_noPriceAtAll_stillPicked_zeroIsKnown() {
        assertThat(pick(List.of(dining(1, "A1", null, null, null, "4.0"), dining(2, "A2", null, null, null, "4.5"))))
                .containsExactly("l:A2*", "d:A1*");
        assertThat(pick(List.of(dining(1, "A1", null, null, null, "4.0"), dining(2, "A2", null, 0L, null, null))))
                .containsExactly("l:A2*", "d:A1*");
    }

    /** TASK-141 TC-03: giá sai đơn vị hoặc chưa biết ⇒ như thiếu giá. */
    @Test
    void task141_tc03_unusablePrice_countsAsMissing() {
        Place wrongUnit = dining(1, "A1", null, 50_000L, Place.PriceUnit.PER_ROOM_NIGHT, null, null, null);
        Place unknown = new Place(UUID.fromString("01900000-0000-7000-8000-000000000002"), X, PlaceType.DINING, "A2",
                null, List.of(), null, null, null, new Place.PlacePrice(null, DataStatus.UNKNOWN,
                Place.PriceUnit.PER_PERSON, true, null, null), null, null, null, "test", Instant.EPOCH);

        assertThat(pick(List.of(wrongUnit, unknown, dining(3, "A3", null, 50_000L, null, null))))
                .containsExactly("l:A3*", "l:A2", "d:A1*");
    }

    /** TASK-141 TC-04: quán có giá nhưng biết chắc đóng đúng bữa vẫn xếp sau quán thiếu giá đang mở. */
    @Test
    void task141_tc04_closedStaysLast_evenWithPrice() {
        List<Place> places = List.of(dining(1, "A1", null, 50_000L, Place.PriceUnit.PER_PERSON, null, null,
                closedTuesday()), dining(2, "A2"), dining(3, "A3"));

        assertThat(pick(places)).containsExactly("l:A2*", "l:A1", "d:A3*");
    }

    /** TASK-141 TC-05: cafe, dessert_drinks chỉ vào chỗ cà phê; bar không vào chỗ nào; loại quán thắng tên. */
    @Test
    void task141_tc05_diningCategoryDecidesSlot() {
        List<Place> places = List.of(
                dining(1, "Trà Việt", null, 50_000L, Place.DiningCategory.CAFE, "5.0"),
                dining(2, "Dacia Tea And Bakery", null, 50_000L, Place.DiningCategory.DESSERT_DRINKS, "5.0"),
                dining(3, "Bar 1", null, 50_000L, Place.DiningCategory.BAR, "5.0"),
                dining(4, "Journeys Cafe", null, null, Place.DiningCategory.RESTAURANT, "3.0"),
                dining(5, "Ốc", null, null, Place.DiningCategory.SEAFOOD, "2.0"),
                dining(6, "Xe đẩy", null, null, Place.DiningCategory.STREET_FOOD, "1.0"));

        assertThat(pick(places)).containsExactly("l:Journeys Cafe*", "l:Xe đẩy", "d:Ốc*", "c:Trà Việt*",
                "c:Dacia Tea And Bakery*");
    }

    /** TASK-141 TC-06: chưa có loại quán ⇒ nhận theo tên như cũ. */
    @Test
    void task141_tc06_nullCategory_byName() {
        assertThat(pick(List.of(dining(1, "Trà Việt"), dining(2, "Cà phê K1")))).containsExactly("l:Trà Việt*",
                "c:Cà phê K1*");
    }

    /** TASK-141 TC-07: không còn quán ăn ⇒ để thiếu bữa, không lấy quán trà, tráng miệng, bar để lấp. */
    @Test
    void task141_tc07_onlyCafeDessertBar_mealsStayEmpty() {
        assertThat(pick(List.of(dining(1, "Trà", null, 1L, Place.DiningCategory.CAFE, null),
                dining(2, "Kem", null, 1L, Place.DiningCategory.DESSERT_DRINKS, null),
                dining(3, "Bar", null, 1L, Place.DiningCategory.BAR, null)))).containsExactly("c:Trà*", "c:Kem*");
        assertThat(pick(List.of(dining(3, "Bar Coffee", null, 1L, Place.DiningCategory.BAR, null)))).isEmpty();
    }

    /** TASK-141 TC-08: trong 3 km trước rồi mới tới đánh giá; cùng trong 3 km thì đánh giá trước khoảng cách. */
    @Test
    void task141_tc08_within3kmBeforeRating() {
        List<Place> places = List.of(dining(1, "Xa", north(3100), null, null, "5.0"),
                dining(2, "Gần", north(100), null, null, "4.0"), dining(3, "Vừa", north(2900), null, null, "4.5"));

        assertThat(pick(places)).containsExactly("l:Vừa*", "l:Xa", "d:Gần*");
    }

    /** TASK-141 TC-09: ngày không có hoạt động ⇒ bỏ qua bán kính; quán thiếu toạ độ ⇒ coi như ngoài bán kính. */
    @Test
    void task141_tc09_radius_noAnchorsOrNoCoordinates() {
        List<Place> places = List.of(dining(1, "Xa", north(9000), null, null, "5.0"),
                dining(2, "Gần", north(100), null, null, "4.0"));

        assertThat(pick(places, List.of(), day())).containsExactly("l:Xa*", "d:Gần*");
        assertThat(pick(List.of(dining(1, "Không toạ độ", null, null, null, "5.0"), places.get(1))))
                .containsExactly("l:Gần*", "d:Không toạ độ*");
    }

    /** TASK-141 TC-10: chỗ cà phê cũng ưu tiên quán có giá. */
    @Test
    void task141_tc10_cafeSlot_pricedFirst() {
        assertThat(pick(List.of(dining(1, "K1", null, null, Place.DiningCategory.CAFE, "5.0"),
                dining(2, "K2", null, 30_000L, Place.DiningCategory.CAFE, null)))).containsExactly("c:K2*", "c:K1*");
    }

    /** TASK-141 TC-14: quán có giá ngoài 3 km không thắng quán chưa có giá trong 3 km; cùng trong 3 km thì có giá trước. */
    @Test
    void task141_tc14_within3kmBeforePrice() {
        List<Place> places = List.of(dining(1, "Giá xa", north(3100), 50_000L, null, "5.0"),
                dining(2, "Gần", north(100), null, null, "4.9"), dining(3, "Giá gần", north(2900), 50_000L, null, null));

        assertThat(pick(places)).containsExactly("l:Giá gần*", "l:Giá xa", "d:Gần*");
    }

    /** TASK-141 TC-16: khớp sở thích trước 3 km; khớp nhiều hơn không làm quán lặp lại ngày sau. */
    @Test
    void task141_tc16_anyInterestBeforeRadius_countAfterNotShown() {
        List<Place> far = List.of(dining(1, "Gần", north(100), 50_000L, null, "5.0"),
                dining(2, "Xa khớp", north(5000), null, Interest.FOOD));
        assertThat(pick(far, List.of(Interest.FOOD), day(SPOT))).containsExactly("l:Xa khớp*", "d:Gần*");

        Interest[] two = {Interest.FOOD, Interest.NATURE};
        List<Place> places = List.of(dining(1, "H1", null, null, two), dining(2, "H2", null, null, two),
                dining(3, "H3", null, null, two), dining(4, "H4", null, null, two),
                dining(5, "M1", null, null, Interest.FOOD), dining(6, "M2", null, null, Interest.FOOD));
        List<List<DiningChoices.Choice>> r = DiningChoices.of(List.of(day(), day()), places, List.of(two));
        assertThat(rows(r.get(1))).startsWith("l:M1*").contains("d:M2*");
    }

    /** TASK-141 TC-15: ngày sau lấy quán chưa gợi ý trước, kể cả khi quán đã gợi ý có giá; hết quán mới thì lặp, có giá trước. */
    @Test
    void task141_tc15_notShownBeforePrice() {
        List<Place> places = List.of(dining(1, "G1", null, 50_000L, null, null), dining(2, "G2", null, 50_000L, null, null),
                dining(3, "K1"), dining(4, "K2"),
                dining(5, "K3"), dining(6, "K4"));

        List<List<DiningChoices.Choice>> r = DiningChoices.of(List.of(day(), day(), day()), places, List.of());

        assertThat(rows(r.get(0))).containsExactly("l:G1*", "l:K1", "d:G2*", "d:K2");
        assertThat(rows(r.get(1))).containsExactly("l:K3*", "l:G1", "d:K4*", "d:G2");
        assertThat(rows(r.get(2))).containsExactly("l:G1*", "l:K1", "d:G2*", "d:K2");
    }

    static final String ESTIMATED = "ước tính theo loại địa điểm";
    static final String REVIEWS = "Bài đánh giá Google Maps";
    static final String MANUAL = "nhập tay";

    /** TASK-159: quán cách {@link #SPOT} {@code meters}, giá có nguồn, điểm và số lượt đánh giá. */
    static Place rated(int n, String name, int meters, Long vnd, String priceSource, String rating, Integer count) {
        return rated(n, name, meters, vnd, priceSource, rating, count, null);
    }

    static Place rated(int n, String name, int meters, Long vnd, String priceSource, String rating, Integer count,
                       Place.DiningCategory category) {
        Place.PlacePrice price = vnd == null ? null
                : new Place.PlacePrice(vnd, DataStatus.KNOWN, Place.PriceUnit.PER_PERSON, true, priceSource,
                Instant.EPOCH);
        return new Place(UUID.fromString(String.format("01900000-0000-7000-8000-%012d", n)), X, PlaceType.DINING, name,
                north(meters), List.of(), null, null, null, price, rating == null ? null : new BigDecimal(rating), count,
                null, "test", Instant.EPOCH, null, null, null, category, null);
    }

    static List<String> pickWithCap(Long cap, Place... places) {
        return rows(DiningChoices.of(List.of(day(SPOT)), List.of(places), List.of(), cap).get(0));
    }

    /** TASK-159 TC-01: giá thật → giá ước tính theo loại → chưa có giá, trước điểm và số lượt đánh giá. */
    @Test
    void task159_tc01_realPriceThenEstimateThenMissing() {
        assertThat(pickWithCap(null, rated(1, "A", 100, 50_000L, ESTIMATED, "5.0", 900),
                rated(2, "B", 100, 60_000L, REVIEWS, "4.0", 50), rated(3, "C", 100, null, null, "5.0", 900)))
                .containsExactly("l:B*", "l:C", "d:A*");
    }

    /** TASK-159 TC-02: bằng đúng mức trần là vừa; hơn 1 đồng xếp sau, dù gần hơn. Mức trần không loại quán. */
    @Test
    void task159_tc02_withinCapFirst() {
        Place over = rated(1, "A", 100, 120_001L, REVIEWS, "4.8", 900);
        Place equal = rated(2, "B", 500, 120_000L, REVIEWS, "4.8", 900);

        assertThat(pickWithCap(120_000L, over, equal)).containsExactly("l:B*", "d:A*");
        assertThat(pickWithCap(null, over, equal)).containsExactly("l:A*", "d:B*");
        assertThat(pickWithCap(1L, over, equal)).containsExactly("l:A*", "d:B*");
    }

    /** TASK-159: mức trần đứng sau loại giá — giá thật vượt trần vẫn trước giá ước tính vừa trần. */
    @Test
    void task159_priceKindBeforeCap() {
        assertThat(pickWithCap(100_000L, rated(1, "A", 100, 50_000L, ESTIMATED, "4.8", 900),
                rated(2, "B", 500, 200_000L, REVIEWS, "4.8", 900))).containsExactly("l:B*", "d:A*");
    }

    /** TASK-159 TC-04: quán chay sau quán khác ở bữa trưa, tối, kể cả khi có giá thật và điểm cao hơn. */
    @Test
    void task159_tc04_vegetarianLastForMeals() {
        assertThat(pickWithCap(null, rated(1, "Cơm chay X", 100, 50_000L, REVIEWS, "5.0", 900),
                rated(2, "Phở Y", 200, 60_000L, ESTIMATED, "4.0", 50),
                rated(3, "Bún Z", 300, null, null, null, null)))
                .containsExactly("l:Phở Y*", "l:Cơm chay X", "d:Bún Z*");
    }

    /** TASK-159 TC-05: trong 3 km chỉ còn quán chay ⇒ chọn quán chay, không lấy quán xa. */
    @Test
    void task159_tc05_onlyVegetarianNearby_stillPicked() {
        assertThat(pickWithCap(null, rated(1, "Cơm chay X", 100, 50_000L, REVIEWS, "5.0", 900),
                rated(2, "Phở Y", 3_100, 60_000L, REVIEWS, "5.0", 900)))
                .containsExactly("l:Cơm chay X*", "d:Phở Y*");
    }

    /** TASK-159 TC-06: từ 4,5 sao và 200 lượt là đáng tin; trong nhóm so khoảng cách, không so điểm. */
    @Test
    void task159_tc06_trustedThenNearer() {
        assertThat(pickWithCap(null, rated(1, "A", 100, 50_000L, REVIEWS, "5.0", 199),
                rated(2, "B", 900, 50_000L, REVIEWS, "4.5", 200),
                rated(3, "C", 1_500, 50_000L, REVIEWS, "4.9", 5_000)))
                .containsExactly("l:B*", "l:A", "d:C*");
        assertThat(pickWithCap(null, rated(1, "A", 100, 50_000L, REVIEWS, "4.4", 5_000),
                rated(2, "B", 900, 50_000L, REVIEWS, "4.5", 200))).containsExactly("l:B*", "d:A*");
    }

    /** TASK-159 TC-07: giá nhập tay ⇒ đáng tin dù chưa có điểm. */
    @Test
    void task159_tc07_manualPriceIsTrusted() {
        assertThat(pickWithCap(null, rated(1, "B", 800, 50_000L, REVIEWS, "4.9", 5_000),
                rated(2, "A", 200, 50_000L, MANUAL, null, null))).containsExactly("l:A*", "d:B*");
        assertThat(pickWithCap(null, rated(1, "B", 800, 50_000L, REVIEWS, "4.9", 5_000),
                rated(2, "A", 200, 50_000L, REVIEWS, null, null))).containsExactly("l:B*", "d:A*");
    }

    /** TASK-159: cùng nhóm, cùng khoảng cách ⇒ so điểm rồi {@code id}. */
    @Test
    void task159_ratingBreaksDistanceTie() {
        assertThat(pickWithCap(null, rated(1, "A", 100, 50_000L, REVIEWS, "4.6", 900),
                rated(2, "B", 100, 50_000L, REVIEWS, "4.9", 900))).containsExactly("l:B*", "d:A*");
    }

    /** TASK-159 TC-08: nhận quán chay theo tên, giữ dấu. */
    @Test
    void task159_tc08_vegetarianByName() {
        for (String name : List.of("Cơm chay Hà Thành", "CHAY TÂM KHỞI", "iVegan Supershop", "Ăn Chay Hông ? plant-based",
                "Roots Plant-based Cafe - Ben Thanh", "Ba Nhất Vegetarian Restaurant", "Katze Vegan & Vegetarian",
                Normalizer.normalize("Cơm chay Hà Thành", Normalizer.Form.NFD))) {
            assertThat(DiningChoices.isVegetarian(name)).as(name).isTrue();
        }
        for (String name : List.of("Cơm cháy Ninh Bình", "Quán Bán Chạy", "Chayote", "Vietnamese Cuisine & Vegetarian Food",
                "MẸT Vietnamese restaurant & Vegetarian Food 3", "Noodle & Roll traditional food and vegetarian restaurant",
                "Oriana Vietnamese Restaurant and Vegetarian/Vegan Foods", "Phở Thìn")) {
            assertThat(DiningChoices.isVegetarian(name)).as(name).isFalse();
        }
        assertThat(DiningChoices.isVegetarian(null)).isFalse();
    }

    /** TASK-159 TC-09: chỗ cà phê không xét quán chay, các luật khác vẫn áp. */
    @Test
    void task159_tc09_cafeSlotIgnoresVegetarian() {
        assertThat(pickWithCap(null,
                rated(1, "Quán K", 500, 40_000L, REVIEWS, "4.8", 900, Place.DiningCategory.CAFE),
                rated(2, "Vegan Cafe", 100, 40_000L, REVIEWS, "4.8", 900, Place.DiningCategory.CAFE),
                rated(3, "Quán E", 50, 40_000L, ESTIMATED, "5.0", 900, Place.DiningCategory.CAFE)))
                .containsExactly("c:Vegan Cafe*", "c:Quán K*", "c:Quán E");
    }

    static List<String> pickWithOrder(DiningChoices.PriceOrder order, Place... places) {
        return rows(DiningChoices.of(List.of(day(SPOT)), List.of(places), List.of(), 60_000L, order).get(0));
    }

    /** TASK-160 TC-03: phương án vượt hạn chi ⇒ quán vừa mức trần trước quán giá thật. */
    @Test
    void task160_tc03_withinCapBeforeRealPrice() {
        Place real = rated(1, "A", 100, 300_000L, REVIEWS, "4.8", 900);
        Place estimate = rated(2, "B", 500, 50_000L, ESTIMATED, "4.0", 50);

        assertThat(pickWithOrder(DiningChoices.PriceOrder.REAL_PRICE_FIRST, real, estimate))
                .containsExactly("l:A*", "d:B*");
        assertThat(pickWithOrder(DiningChoices.PriceOrder.WITHIN_CAP_FIRST, real, estimate))
                .containsExactly("l:B*", "d:A*");
    }

    /** TASK-160 TC-04: rẻ nhất trước, chưa có giá sau cùng; quán chay, quán xa vẫn sau. */
    @Test
    void task160_tc04_cheapestFirst_missingPriceLast() {
        assertThat(pickWithOrder(DiningChoices.PriceOrder.CHEAPEST_FIRST,
                rated(1, "A", 100, 80_000L, REVIEWS, "4.8", 900), rated(2, "B", 500, 40_000L, ESTIMATED, "4.0", 50),
                rated(3, "C", 50, null, null, "5.0", 900), rated(4, "Cơm chay D", 50, 10_000L, REVIEWS, "5.0", 900),
                rated(5, "E", 3_100, 10_000L, REVIEWS, "5.0", 900)))
                .containsExactly("l:B*", "l:C", "d:A*", "d:Cơm chay D");
    }

    /** TASK-160: chỗ cà phê không tính tiền nên không đổi cách xếp. */
    @Test
    void task160_cafeOrderUnchanged() {
        Place real = rated(1, "Quán K", 100, 90_000L, REVIEWS, "4.8", 900, Place.DiningCategory.CAFE);
        Place cheap = rated(2, "Quán E", 100, 20_000L, ESTIMATED, "4.8", 900, Place.DiningCategory.CAFE);

        assertThat(pickWithOrder(DiningChoices.PriceOrder.CHEAPEST_FIRST, cheap, real))
                .containsExactly("c:Quán K*", "c:Quán E*");
    }
}
