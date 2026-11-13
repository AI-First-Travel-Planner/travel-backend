package com.aitravelplanner.integrations.places;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.Place.PriceUnit;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-008 · FR-T008-1, FR-T008-2 · {@code place-api.md} §5 + phiếu §5.3. */
class MockPlaceSourceTest {

    static final List<String> DESTINATIONS = List.of("01", "02", "03", "04", "05", "06");

    final MockPlaceSource source = new MockPlaceSource();

    static UUID destination(String dd) {
        return UUID.fromString("01900000-0000-7000-8000-0000000000" + dd);
    }

    static UUID placeId(String dd, int ss) {
        return UUID.fromString("01900000-0000-7000-8000-0000000e" + dd + String.format("%02d", ss));
    }

    Place place(String dd, int ss) {
        return source.placesOf(destination(dd)).stream()
                .filter(p -> p.id().equals(placeId(dd, ss)))
                .findFirst().orElseThrow();
    }

    List<Place> all() {
        return DESTINATIONS.stream().flatMap(dd -> source.placesOf(destination(dd)).stream()).toList();
    }

    @Test
    void tenPlacesPerDestination_withIdPatternAndTypes() {
        for (String dd : DESTINATIONS) {
            List<Place> places = source.placesOf(destination(dd));
            assertThat(places).hasSize(10);
            assertThat(places).extracting(Place::id)
                    .containsExactlyInAnyOrderElementsOf(IntStream.rangeClosed(1, 10).mapToObj(ss -> placeId(dd, ss)).toList());
            assertThat(places).allMatch(p -> p.destinationId().equals(destination(dd)));
            for (int ss = 1; ss <= 10; ss++) {
                PlaceType expected = ss <= 6 ? PlaceType.ATTRACTION : ss <= 8 ? PlaceType.LODGING : PlaceType.DINING;
                assertThat(place(dd, ss).type()).as("type of %s-%02d", dd, ss).isEqualTo(expected);
            }
        }
    }

    @Test
    void unknownDestination_returnsEmpty() {
        assertThat(source.placesOf(UUID.fromString("01900000-0000-7000-8000-000000000007"))).isEmpty();
        assertThat(source.placesOf(UUID.randomUUID())).isEmpty();
    }

    @Test
    void namesAreGenericMockNames() {
        assertThat(place("02", 1).name()).isEqualTo("Điểm tham quan mẫu 02-01");
        assertThat(place("02", 7).name()).isEqualTo("Lưu trú mẫu 02-07");
        assertThat(place("02", 9).name()).isEqualTo("Quán ăn mẫu 02-09");
    }

    @Test
    void place01_fullData() {
        Place p = place("03", 1);
        assertThat(p.openingHours().status()).isEqualTo(DataStatus.KNOWN);
        assertThat(p.openingHours().weekly()).hasSize(7);
        assertThat(p.openingHours().weekly()).allSatisfy(d -> {
            assertThat(d.closed()).isFalse();
            assertThat(d.periods()).containsExactly(new Place.Period(LocalTime.of(8, 0), LocalTime.of(17, 0)));
        });
        assertThat(p.openingHours().weekly()).extracting(Place.DayHours::dayOfWeek).containsExactly(1, 2, 3, 4, 5, 6, 7);
        assertThat(p.openingHours().closedDates()).isEmpty();
        assertThat(p.visitDuration().minutes()).isEqualTo(45);
        assertThat(p.visitDuration().status()).isEqualTo(DataStatus.KNOWN);
        assertThat(p.visitDuration().source()).isEqualTo("nhập tay");
        assertThat(p.visitDuration().updatedAt()).isEqualTo(Instant.parse("2026-10-22T00:00:00Z"));
        assertThat(p.price().amountVnd()).isEqualTo(120000L);
        assertThat(p.price().unit()).isEqualTo(PriceUnit.PER_PERSON);
        assertThat(p.price().status()).isEqualTo(DataStatus.KNOWN);
        assertThat(p.rating()).isEqualByComparingTo("4.6");
        assertThat(p.ratingCount()).isEqualTo(12850);
        assertThat(p.interestTags()).containsExactly(Interest.CULTURE_HISTORY, Interest.PHOTOGRAPHY);
        assertThat(p.dishes()).isNull();
        assertThat(p.providerUrl()).isNull();
        assertThat(p.source()).isEqualTo("Dữ liệu mẫu (mock)");
        assertThat(p.updatedAt()).isEqualTo(Instant.parse("2026-10-20T00:00:00Z"));
    }

    @Test
    void coordinates_centerPlusOffset() {
        Place p = place("02", 1);
        assertThat(p.coordinates().lat()).isEqualByComparingTo(new BigDecimal("16.0554"));
        assertThat(p.coordinates().lng()).isEqualByComparingTo(new BigDecimal("108.2032"));
        Place q = place("01", 10);
        assertThat(q.coordinates().lat()).isEqualByComparingTo(new BigDecimal("21.0385"));
        assertThat(q.coordinates().lng()).isEqualByComparingTo(new BigDecimal("105.8642"));
    }

    @Test
    void missingDataCases_nullPlusUnknown() {
        for (String dd : DESTINATIONS) {
            Place hoursUnknown = place(dd, 2);
            assertThat(hoursUnknown.openingHours().status()).isEqualTo(DataStatus.UNKNOWN);
            assertThat(hoursUnknown.openingHours().weekly()).isNull();
            assertThat(hoursUnknown.openingHours().source()).isNull();
            assertThat(hoursUnknown.openingHours().updatedAt()).isNull();

            Place durationUnknown = place(dd, 3);
            assertThat(durationUnknown.visitDuration().minutes()).isNull();
            assertThat(durationUnknown.visitDuration().status()).isEqualTo(DataStatus.UNKNOWN);
            assertThat(durationUnknown.visitDuration().source()).isNull();

            Place priceUnknown = place(dd, 4);
            assertThat(priceUnknown.price().amountVnd()).isNull();
            assertThat(priceUnknown.price().status()).isEqualTo(DataStatus.UNKNOWN);
            assertThat(priceUnknown.price().unit()).isEqualTo(PriceUnit.PER_PERSON);
            assertThat(priceUnknown.price().source()).isNull();

            assertThat(place(dd, 5).coordinates()).isNull();
            assertThat(place(dd, 5).price().amountVnd()).isEqualTo(40000L);

            Place diningNoPrice = place(dd, 10);
            assertThat(diningNoPrice.price().amountVnd()).isNull();
            assertThat(diningNoPrice.price().status()).isEqualTo(DataStatus.UNKNOWN);
        }
    }

    @Test
    void neverZeroForUnknown_andAlwaysSourcedEstimates() {
        assertThat(all()).hasSize(60);
        assertThat(all()).allSatisfy(p -> {
            assertThat((Object) p.price().amountVnd()).isNotEqualTo(Long.valueOf(0L));
            assertThat((Object) p.visitDuration().minutes()).isNotEqualTo(Integer.valueOf(0));
            assertThat(p.price().isEstimate()).isTrue();
            assertThat(p.source()).isNotBlank();
            if (p.visitDuration().status() == DataStatus.KNOWN) {
                assertThat(p.visitDuration().source()).isEqualTo("nhập tay");
            }
        });
    }

    @Test
    void place06_closedOnMonday() {
        Place p = place("04", 6);
        Place.DayHours monday = p.openingHours().weekly().get(0);
        assertThat(monday.dayOfWeek()).isEqualTo(1);
        assertThat(monday.closed()).isTrue();
        assertThat(monday.periods()).isEmpty();
        assertThat(p.openingHours().weekly().subList(1, 7)).allSatisfy(d -> {
            assertThat(d.closed()).isFalse();
            assertThat(d.periods()).containsExactly(new Place.Period(LocalTime.of(8, 0), LocalTime.of(17, 0)));
        });
    }

    @Test
    void lodging_perRoomNight_withStaticProviderUrl() {
        Place l7 = place("05", 7);
        Place l8 = place("05", 8);
        assertThat(l7.price().unit()).isEqualTo(PriceUnit.PER_ROOM_NIGHT);
        assertThat(l7.price().amountVnd()).isEqualTo(600000L);
        assertThat(l8.price().amountVnd()).isEqualTo(1200000L);
        assertThat(l7.providerUrl()).isEqualTo("https://example.invalid/lodging/0507");
        assertThat(l8.providerUrl()).isEqualTo("https://example.invalid/lodging/0508");
        assertThat(l7.providerUrl()).doesNotContain("?");
        assertThat(l8.rating()).isNull();
        assertThat(l8.ratingCount()).isNull();
        assertThat(l7.visitDuration().status()).isEqualTo(DataStatus.UNKNOWN);
        assertThat(all()).filteredOn(p -> p.type() != PlaceType.LODGING).allMatch(p -> p.providerUrl() == null);
    }

    @Test
    void dining_hasDishes_othersNull() {
        assertThat(place("06", 9).dishes()).containsExactly("Món mẫu A", "Món mẫu B");
        assertThat(place("06", 10).dishes()).containsExactly("Món mẫu C");
        assertThat(place("06", 9).price().amountVnd()).isEqualTo(80000L);
        assertThat(all()).filteredOn(p -> p.type() != PlaceType.DINING).allMatch(p -> p.dishes() == null);
    }

    @Test
    void deterministic() {
        assertThat(source.placesOf(destination("02"))).isEqualTo(new MockPlaceSource().placesOf(destination("02")));
        assertThat(source.placesOf(destination("02"))).isEqualTo(source.placesOf(destination("02")));
    }
}
