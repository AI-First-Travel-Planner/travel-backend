package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-028 §6, §10 TC-01 → TC-05 · chọn lưu trú theo điểm đến, ăn uống theo ngày. */
class StayChoicesTest {

    static final UUID X = UUID.fromString("01900000-0000-7000-8000-000000000001");
    static final UUID Y = UUID.fromString("01900000-0000-7000-8000-000000000002");

    static Place place(int n, UUID destination, PlaceType type, String rating, Interest... tags) {
        UUID id = UUID.fromString(String.format("01900000-0000-7000-8000-%012d", n));
        return new Place(id, destination, type, "P" + n, null, List.of(tags), null, null, null, null,
                rating == null ? null : new BigDecimal(rating), null, null, "test", Instant.EPOCH);
    }

    static List<String> dining(List<DiningChoices.Choice> day) {
        return day.stream().map(c -> c.place().name()).toList();
    }

    static List<String> names(List<Place> places) {
        return places.stream().map(Place::name).toList();
    }

    @Test
    void tc01_lodging_byInterestMatchThenRatingThenId() {
        List<Place> places = List.of(
                place(5, X, PlaceType.LODGING, null),
                place(4, X, PlaceType.LODGING, "4.9"),
                place(3, X, PlaceType.LODGING, null, Interest.FOOD),
                place(2, X, PlaceType.LODGING, "4.5", Interest.FOOD),
                place(1, X, PlaceType.LODGING, null, Interest.FOOD, Interest.CULTURE_HISTORY),
                place(6, X, PlaceType.ATTRACTION, "5.0", Interest.FOOD, Interest.CULTURE_HISTORY));

        StayChoices.Result r = StayChoices.of(List.of(X), List.of(X), places,
                List.of(Interest.FOOD, Interest.CULTURE_HISTORY));

        assertThat(r.lodging()).hasSize(1);
        assertThat(r.lodging().get(0).destinationId()).isEqualTo(X);
        assertThat(names(r.lodging().get(0).choices())).containsExactly("P1", "P2", "P3");
    }

    @Test
    void tc02_tieBreakById() {
        List<Place> places = List.of(place(9, X, PlaceType.LODGING, null), place(7, X, PlaceType.LODGING, null));

        StayChoices.Result r = StayChoices.of(List.of(X), List.of(X), places, List.of());

        assertThat(names(r.lodging().get(0).choices())).containsExactly("P7", "P9");
    }

    @Test
    void tc03_noLodging_emptyChoicesStillPresent() {
        StayChoices.Result r = StayChoices.of(List.of(X, Y), List.of(X, Y),
                List.of(place(1, X, PlaceType.LODGING, null)), List.of());

        assertThat(r.lodging()).extracting(StayChoices.LodgingOptions::destinationId).containsExactly(X, Y);
        assertThat(r.lodging().get(1).choices()).isEmpty();
        assertThat(r.diningByDay()).containsExactly(List.of(), List.of());
    }

    @Test
    void tc04_diningRotatesUnseenWhenAllTie() {
        List<Place> places = new ArrayList<>();
        for (int n = 1; n <= 7; n++) {
            places.add(place(n, X, PlaceType.DINING, null));
        }

        StayChoices.Result r = StayChoices.of(List.of(X), List.of(X, X, X), places, List.of(Interest.FOOD));

        assertThat(r.diningByDay()).hasSize(3);
        // TASK-080: mỗi ngày trưa (đang chọn, dự phòng) rồi tối; thứ tự chọn trưa → tối → dự phòng trưa → dự phòng tối.
        assertThat(dining(r.diningByDay().get(0))).containsExactly("P1", "P3", "P2", "P4");
        assertThat(dining(r.diningByDay().get(1))).containsExactly("P5", "P7", "P6", "P1");
        assertThat(dining(r.diningByDay().get(2))).containsExactly("P1", "P3", "P2", "P4");
    }

    @Test
    void tc04b_secondDayRepeatsSuitableBeforeUnsuitable() {
        List<Place> places = List.of(
                place(1, X, PlaceType.DINING, null, Interest.FOOD),
                place(2, X, PlaceType.DINING, null, Interest.FOOD),
                place(3, X, PlaceType.DINING, null, Interest.FOOD),
                place(4, X, PlaceType.DINING, null, Interest.FOOD),
                place(5, X, PlaceType.DINING, null),
                place(6, X, PlaceType.DINING, null));

        StayChoices.Result r = StayChoices.of(List.of(X), List.of(X, X), places, List.of(Interest.FOOD));

        assertThat(dining(r.diningByDay().get(0))).containsExactly("P1", "P3", "P2", "P4");
        assertThat(dining(r.diningByDay().get(1))).containsExactly("P1", "P3", "P2", "P4");
    }

    @Test
    void tc04c_fewSuitable_fillWithRest() {
        List<Place> places = List.of(
                place(1, X, PlaceType.DINING, null, Interest.FOOD),
                place(2, X, PlaceType.DINING, null),
                place(3, X, PlaceType.DINING, null),
                place(4, X, PlaceType.DINING, null));

        StayChoices.Result r = StayChoices.of(List.of(X), List.of(X, X), places, List.of(Interest.FOOD));

        assertThat(dining(r.diningByDay().get(0))).containsExactly("P1", "P3", "P2", "P4");
        assertThat(dining(r.diningByDay().get(1))).containsExactly("P1", "P3", "P2", "P4");
    }

    @Test
    void tc05_diningPerDestination_eachStartsFromTop() {
        List<Place> places = List.of(
                place(1, X, PlaceType.DINING, null), place(2, X, PlaceType.DINING, null),
                place(3, X, PlaceType.DINING, null), place(4, X, PlaceType.DINING, null),
                place(11, Y, PlaceType.DINING, null), place(12, Y, PlaceType.DINING, null));

        StayChoices.Result r = StayChoices.of(List.of(X, Y), List.of(X, X, Y), places, List.of());

        assertThat(dining(r.diningByDay().get(0))).containsExactly("P1", "P3", "P2", "P4");
        assertThat(dining(r.diningByDay().get(1))).containsExactly("P1", "P3", "P2", "P4");
        assertThat(dining(r.diningByDay().get(2))).containsExactly("P11", "P12");
    }

    static Place lodging(int n, Long vnd, Place.PriceUnit unit, String rating, Interest... tags) {
        return new Place(UUID.fromString(String.format("01900000-0000-7000-8000-%012d", n)), X, PlaceType.LODGING,
                "P" + n, null, List.of(tags), null, null, null, vnd == null ? null : new Place.PlacePrice(vnd,
                Place.DataStatus.KNOWN, unit, true, "test", Instant.EPOCH),
                rating == null ? null : new BigDecimal(rating), null, null, "test", Instant.EPOCH);
    }

    static List<String> lodging(List<Place> places) {
        return names(StayChoices.of(List.of(X), List.of(X), places, List.of(Interest.RELAXATION)).lodging().get(0)
                .choices());
    }

    /** TASK-141 TC-11: nơi ở có giá phòng/đêm trước; trong mỗi nhóm giữ sở thích → đánh giá → id. */
    @Test
    void task141_tc11_lodging_pricedFirst_thenInterestRatingId() {
        Place.PriceUnit night = Place.PriceUnit.PER_ROOM_NIGHT;

        assertThat(lodging(List.of(lodging(1, null, null, "4.9", Interest.RELAXATION), lodging(2, 900_000L, night, null),
                lodging(3, 800_000L, night, "4.0"), lodging(4, 700_000L, night, null, Interest.RELAXATION))))
                .containsExactly("P4", "P3", "P2");
        assertThat(lodging(List.of(lodging(1, null, null, "4.9"), lodging(2, 900_000L, night, null))))
                .containsExactly("P2", "P1");
    }

    /** TASK-141 TC-12: không nơi nào có giá, hoặc giá sai đơn vị ⇒ thứ tự như cũ. */
    @Test
    void task141_tc12_lodging_noUsablePrice_unchangedOrder() {
        assertThat(lodging(List.of(lodging(1, null, null, "4.0"), lodging(2, null, null, "4.9"),
                lodging(3, 500_000L, Place.PriceUnit.PER_PERSON, null)))).containsExactly("P2", "P1", "P3");
    }
}
