package com.aitravelplanner.assistant.domain;

import com.aitravelplanner.assistant.domain.PlaceRetrieval.DestinationPlaces;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-073 §10 TC-05. */
class PlaceRetrievalTest {

    static final MockPlaceSource SOURCE = new MockPlaceSource();
    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final UUID HOI_AN = UUID.fromString("01900000-0000-7000-8000-000000000003");
    static final List<DestinationPlaces> BOTH = List.of(
            new DestinationPlaces("Đà Nẵng", SOURCE.placesOf(DA_NANG)),
            new DestinationPlaces("Hội An", SOURCE.placesOf(HOI_AN)));

    static final List<DestinationPlaces> WITH_HCM = List.of(BOTH.get(0),
            new DestinationPlaces("TP.HCM", SOURCE.placesOf(HOI_AN)));

    static List<Place> select(String question, int limit) {
        return PlaceRetrieval.select(question, List.of(), BOTH, List.of(), limit);
    }

    static UUID onlyDestination(List<Place> places) {
        assertThat(places).extracting(Place::destinationId).containsOnly(places.get(0).destinationId());
        return places.get(0).destinationId();
    }

    @Test
    void destinationNamed_withOrWithoutAccents_comesFirst_othersStillSent() {
        assertThat(onlyDestination(select("Ở Hội An có gì?", 10))).isEqualTo(HOI_AN);
        assertThat(onlyDestination(select("da nang co gi", 10))).isEqualTo(DA_NANG);
        assertThat(onlyDestination(select("hoian co gi", 10))).isEqualTo(HOI_AN);
        assertThat(select("Ở Hội An có gì?", 120)).hasSize(20);
    }

    @Test
    void currentQuestionBeatsEarlierMessages_newestEarlierMessageBeatsOlder() {
        assertThat(onlyDestination(PlaceRetrieval.select("Còn Hội An thì sao?", List.of("Đà Nẵng có gì?"), BOTH,
                List.of(), 10))).isEqualTo(HOI_AN);
        assertThat(onlyDestination(PlaceRetrieval.select("Ở đó ăn gì?", List.of("Hội An có gì?", "Đà Nẵng có gì?"),
                BOTH, List.of(), 10))).isEqualTo(DA_NANG);
    }

    @Test
    void hoChiMinhCity_everyCommonName() {
        for (String q : List.of("Sài Gòn có gì chơi?", "sai gon", "TPHCM có gì", "HCM", "Thành phố Hồ Chí Minh",
                "TP.HCM")) {
            assertThat(onlyDestination(PlaceRetrieval.select(q, List.of(), WITH_HCM, List.of(), 10))).as(q)
                    .isEqualTo(HOI_AN);
        }
    }

    @Test
    void shownPlaces_alwaysFirst() {
        UUID shown = SOURCE.placesOf(DA_NANG).get(9).id();

        assertThat(PlaceRetrieval.select("Hội An", List.of(), BOTH, List.of(shown), 3).get(0).id()).isEqualTo(shown);
    }

    @Test
    void noDestination_evenShare_withinLimit() {
        List<Place> chosen = select("Cuối tuần đi đâu?", 6);

        assertThat(chosen).hasSize(6);
        assertThat(chosen).filteredOn(p -> p.destinationId().equals(DA_NANG)).hasSize(3);
        assertThat(chosen).noneMatch(p -> p.type() == PlaceType.LODGING);
    }

    @Test
    void dishAndEatingWords_diningFirst() {
        List<Place> chosen = select("Đà Nẵng ăn món mẫu A ở quán nào?", 2);

        assertThat(chosen).allMatch(p -> p.type() == PlaceType.DINING);
        assertThat(chosen.get(0).dishes()).contains("Món mẫu A");
        assertThat(select("Da Nang an quan nao", 2)).allMatch(p -> p.type() == PlaceType.DINING);
    }

    /** "Hội An", "an toàn" không phải "ăn"; "chưa" không phải "chùa". */
    @Test
    void lookAlikeWordsWithoutAccents_notKeywords() {
        List<Place> neutral = select("Đà Nẵng, Hội An", 20);

        assertThat(select("Hội An và Đà Nẵng có an toàn không, mình chưa đi", 20)).isEqualTo(neutral);
        assertThat(select("hoi an va da nang", 20)).isEqualTo(neutral);
    }

    /** BUG-015: nhiều quán hơn trần thì quán không được chiếm hết chỗ của kiểu nơi khác cùng được nhắc. */
    @Test
    void severalWants_eachGetsAShare_evenWhenDiningAloneFillsTheLimit() {
        List<DestinationPlaces> crowded = List.of(new DestinationPlaces("Đà Nẵng", crowdedPlaces()));

        List<Place> chosen = PlaceRetrieval.select("có biển và cafe view đẹp", List.of("đi Đà Nẵng 3 ngày"), crowded,
                List.of(), 120);

        assertThat(chosen).hasSize(120);
        assertThat(chosen).filteredOn(p -> p.interestTags().contains(Interest.BEACH)).hasSize(3);
        assertThat(PlaceRetrieval.select("lên plan đi", List.of("đi Đà Nẵng 3 ngày", "quán cafe nào đẹp?"), crowded,
                List.of(), 120)).filteredOn(p -> p.type() == PlaceType.ATTRACTION).hasSizeGreaterThanOrEqualTo(3);
        assertThat(PlaceRetrieval.select("quán cafe nào đẹp?", List.of("đi Đà Nẵng 3 ngày"), crowded, List.of(), 120))
                .allMatch(p -> p.type() == PlaceType.DINING);
    }

    /** 150 quán đánh giá cao, 3 bãi biển đánh giá thấp. */
    private static List<Place> crowdedPlaces() {
        return IntStream.range(0, 153).mapToObj(i -> {
            boolean beach = i >= 150;
            return new Place(new UUID(1, i), DA_NANG, beach ? PlaceType.ATTRACTION : PlaceType.DINING,
                    beach ? "Bãi tắm mẫu " + i : "Quán mẫu " + i, null, beach ? List.of(Interest.BEACH) : List.of(),
                    List.of(), null, null, null, new BigDecimal(beach ? "3.5" : "4.9"), 10, null, "test", null);
        }).toList();
    }

    @Test
    void sameInput_sameOrder() {
        assertThat(select("biển", 20)).isEqualTo(select("biển", 20));
    }
}
