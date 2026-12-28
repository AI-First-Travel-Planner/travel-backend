package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.application.PlanPipelineDiversityTest.Script;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.OptionDiversity;
import com.aitravelplanner.planner.domain.OptionPace;
import com.aitravelplanner.planner.domain.PlanningInput;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.assertAllValid;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.attraction;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.fiftySpots;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.of;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.perDay;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.placeServiceWith;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.spot;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-144 §10 TC-09 → TC-12 — code thay địa điểm trùng trong pipeline, bù từ danh mục tắt. */
class PlanPipelineDuplicateTest {

    private static final PlanningInput TWO_DAYS = input(9_000_000L, 2, DA_NANG);

    /** Hai ngày: 1–4 rồi 5–8; phương án sau lấy bớt của phương án trước nên nằm trọn trong đó. */
    private static final PlannerResponse NESTED = new PlannerResponse(List.of(
            option(List.of(1, 2, 3, 4), List.of(5, 6, 7, 8)), option(List.of(1, 2, 3), List.of(5, 6, 7)),
            option(List.of(1, 2), List.of(5, 6))));

    @SafeVarargs
    private static OptionChoice option(List<Integer>... days) {
        return new OptionChoice(IntStream.range(0, days.length).mapToObj(d -> new DayChoice(d + 1,
                spots(days[d].stream().limit(2)), spots(days[d].stream().skip(2)), List.of(), List.of())).toList());
    }

    private static List<UUID> spots(Stream<Integer> n) {
        return n.map(PlanPipelinePaceTest::spot).toList();
    }

    private static PipelineResult run(PlaceService places, Script ai) {
        return ai.pipeline(places).run(TWO_DAYS, s -> { }, ids());
    }

    private static List<UUID> placesOf(GeneratedOption o) {
        return o.plan().days().stream().flatMap(d -> d.activities().stream()).map(a -> a.place().id()).toList();
    }

    private static int reusingPairs(PipelineResult r) {
        return OptionDiversity.reusingPairs(r.options().stream().map(o -> Set.copyOf(placesOf(o))).toList());
    }

    /** 8 nơi của {@link #NESTED}, cộng 20 nơi mở lúc 22:00: đủ địa điểm trên giấy nhưng không nơi nào xếp được. */
    private static PlaceService restOpenAtNight() {
        List<Place> all = new ArrayList<>();
        IntStream.rangeClosed(1, 28).forEach(n -> {
            Place p = attraction(spot(n), 16.04 + 0.003 * (n % 7), 108.20, 60, List.of(Interest.NATURE));
            all.add(n <= 8 ? p : openAt(p, LocalTime.of(22, 0), LocalTime.of(23, 0)));
        });
        return placeServiceWith(all);
    }

    @Test
    void tc09_sparserInsideDenser_oneCall_noPairReusesMoreThanHalf_pacesKept() {
        Script ai = new Script(() -> NESTED);

        PipelineResult r = run(fiftySpots(), ai);

        assertThat(ai.requests).hasSize(1);
        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactlyInAnyOrder(OptionPace.values());
        assertThat(perDay(of(r, OptionPace.PACKED))).containsExactly(4, 4);
        assertThat(perDay(of(r, OptionPace.BALANCED))).containsExactly(3, 3);
        assertThat(perDay(of(r, OptionPace.RELAXED))).containsExactly(2, 2);
        assertThat(reusingPairs(r)).isZero();
        assertAllValid(TWO_DAYS, r);
    }

    @Test
    void tc10_noOtherPlaceFits_oneCall_threeOptionsKept() {
        Script ai = new Script(() -> NESTED);

        PipelineResult r = run(restOpenAtNight(), ai);

        assertThat(ai.requests).hasSize(1);
        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactlyInAnyOrder(OptionPace.values());
        assertThat(reusingPairs(r)).isPositive();
        assertAllValid(TWO_DAYS, r);
    }

    @Test
    void tc11_repeatedPlace_noExtra_replacedFromCatalog() {
        Script ai = new Script(() -> new PlannerResponse(List.of(option(List.of(1, 2, 3, 4), List.of(1, 5, 6, 7)),
                option(List.of(11, 12, 13), List.of(14, 15, 16)), option(List.of(21, 22), List.of(23, 24)))));

        PipelineResult r = run(fiftySpots(), ai);

        assertThat(placesOf(of(r, OptionPace.PACKED))).hasSize(8).doesNotHaveDuplicates().contains(spot(1));
        assertAllValid(TWO_DAYS, r);
    }

    @Test
    void tc12_missingPace_oneCall_malformedOrNoOptionFirst_secondCall() {
        Script missing = new Script(() -> new PlannerResponse(List.of(option(List.of(1, 2), List.of(3, 4)))),
                () -> NESTED);
        assertThat(run(fiftySpots(), missing).options()).extracting(GeneratedOption::pace)
                .containsExactly(OptionPace.RELAXED);
        assertThat(missing.requests).hasSize(1);

        Script malformed = new Script(() -> new PlannerResponse(List.of()), () -> NESTED);
        assertThat(run(fiftySpots(), malformed).options()).hasSize(3);
        assertThat(malformed.requests).hasSize(2);

        Script noOption = new Script(() -> new PlannerResponse(List.of(option(List.of(98), List.of(99)))),
                () -> NESTED);
        assertThat(run(fiftySpots(), noOption).options()).hasSize(3);
        assertThat(noOption.requests).hasSize(2);
    }

    private static Place openAt(Place p, LocalTime opens, LocalTime closes) {
        List<Place.DayHours> weekly = IntStream.rangeClosed(1, 7).mapToObj(d -> new Place.DayHours(d, false,
                List.of(new Place.Period(opens, closes)))).toList();
        return new Place(p.id(), p.destinationId(), p.type(), p.name(), p.coordinates(), p.interestTags(), p.dishes(),
                new Place.OpeningHours(p.openingHours().status(), weekly, List.of(), p.source(), p.updatedAt()),
                p.visitDuration(), p.price(), p.rating(), p.ratingCount(), p.providerUrl(), p.source(), p.updatedAt());
    }
}
