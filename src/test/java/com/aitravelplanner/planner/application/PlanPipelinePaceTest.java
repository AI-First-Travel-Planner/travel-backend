package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.OptionPace;
import com.aitravelplanner.planner.domain.PlanValidator;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.RetainedActivity;
import com.aitravelplanner.planner.domain.ScheduledPlan;
import com.aitravelplanner.trip.application.DestinationService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.HOI_AN;
import static com.aitravelplanner.planner.application.PipelineFixtures.NOW;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.place;
import static com.aitravelplanner.planner.application.PipelineFixtures.retained;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * TASK-138 §10 TC-12 → TC-15 — ba nhịp đi trong pipeline. Địa điểm tự khai: 50 điểm tham quan Đà Nẵng …11 → …60, mỗi
 * điểm 60 phút, mở 08:00–21:00.
 */
class PlanPipelinePaceTest {

    static Place attraction(UUID id, double lat, double lng, int minutes, List<Interest> tags) {
        List<Place.DayHours> weekly = IntStream.rangeClosed(1, 7).mapToObj(d -> new Place.DayHours(d, false,
                List.of(new Place.Period(LocalTime.of(8, 0), LocalTime.of(21, 0))))).toList();
        return new Place(id, DA_NANG, PlaceType.ATTRACTION, "Điểm thử " + id.toString().substring(32),
                new Place.Coordinates(BigDecimal.valueOf(lat), BigDecimal.valueOf(lng)), tags, null,
                new Place.OpeningHours(DataStatus.KNOWN, weekly, List.of(), "thử", NOW),
                new Place.VisitDuration(minutes, DataStatus.KNOWN, "thử", NOW), null, new BigDecimal("4.0"), 100, null,
                "thử", NOW);
    }

    /** Điểm tham quan tự khai, cộng nơi ở và quán ăn mẫu của Đà Nẵng. */
    static PlaceService placeServiceWith(Collection<Place> attractions) {
        List<Place> all = new ArrayList<>(attractions);
        new MockPlaceSource().placesOf(DA_NANG).stream().filter(p -> p.type() != PlaceType.ATTRACTION)
                .forEach(all::add);
        return new PlaceService(destination -> DA_NANG.equals(destination) ? all : List.of(),
                mock(DestinationService.class));
    }

    static UUID spot(int n) {
        return place("02" + (n + 10));
    }

    static PlaceService fiftySpots() {
        return placeServiceWith(IntStream.rangeClosed(1, 50).mapToObj(n -> attraction(spot(n),
                16.04 + 0.003 * (n % 7), 108.20 + 0.004 * (n / 7), 60, List.of(Interest.NATURE))).toList());
    }

    /** Mỗi ngày 4 nơi (2 sáng, 2 chiều), không lặp trong phương án, bắt đầu từ nơi thứ {@code first}. */
    static OptionChoice fourPerDay(int days, int first) {
        return new OptionChoice(IntStream.range(0, days).mapToObj(d -> new DayChoice(d + 1,
                List.of(spot(first + 4 * d), spot(first + 4 * d + 1)),
                List.of(spot(first + 4 * d + 2), spot(first + 4 * d + 3)), List.of(), List.of())).toList());
    }

    static PipelineResult run(PlanningInput in, OptionChoice... options) {
        PlanPipeline pipeline = new PlanPipeline(fiftySpots(), req -> new PlannerResponse(List.of(options)), 15);
        pipeline.setCatalogFill(true);
        return pipeline.run(in, s -> { }, ids());
    }

    static List<Integer> perDay(GeneratedOption o) {
        return o.plan().days().stream().map(OptionPace::placesIn).toList();
    }

    static GeneratedOption of(PipelineResult r, OptionPace pace) {
        return r.options().stream().filter(o -> o.pace() == pace).findFirst().orElseThrow();
    }

    static void assertAllValid(PlanningInput in, PipelineResult r) {
        assertThat(r.options()).allSatisfy(o -> assertThat(new PlanValidator().validate(in.toFrame(), o.plan(),
                in.retained()).violations()).isEmpty());
    }

    @Test
    void tc12_threeFullOptions_4_3_2PlacesPerDay_sparseOnesNotRefilled() {
        PlanningInput in = input(9_000_000L, 3, DA_NANG);

        PipelineResult r = run(in, fourPerDay(3, 1), fourPerDay(3, 13), fourPerDay(3, 25));

        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactlyInAnyOrder(OptionPace.values());
        assertThat(perDay(of(r, OptionPace.PACKED))).containsExactly(4, 4, 4);
        assertThat(perDay(of(r, OptionPace.BALANCED))).containsExactly(3, 3, 3);
        assertThat(perDay(of(r, OptionPace.RELAXED))).containsExactly(2, 2, 2);
        assertAllValid(in, r);
    }

    @Test
    void sparseOptionsFilledUpToTheirCap() {
        // AI chỉ cho 2 nơi buổi sáng mỗi ngày: phương án dày được bù tới 4, vừa tới 3, thưa giữ 2.
        PlanningInput in = input(9_000_000L, 2, DA_NANG);
        List<OptionChoice> two = IntStream.of(1, 11, 21).mapToObj(first -> new OptionChoice(IntStream.range(0, 2)
                .mapToObj(d -> new DayChoice(d + 1, List.of(spot(first + 2 * d), spot(first + 2 * d + 1)), List.of(),
                        List.of(), List.of())).toList())).toList();

        PipelineResult r = run(in, two.toArray(OptionChoice[]::new));

        assertThat(perDay(of(r, OptionPace.PACKED))).containsExactly(4, 4);
        assertThat(perDay(of(r, OptionPace.BALANCED))).containsExactly(3, 3);
        assertThat(perDay(of(r, OptionPace.RELAXED))).containsExactly(2, 2);
        assertAllValid(in, r);
    }

    @Test
    void tc13_fiveRetainedOnDayOne_keptInEveryOption_nothingAdded() {
        List<RetainedActivity> kept = List.of(retained(1, "0251", "08:00", "09:00", true, false),
                retained(1, "0252", "10:00", "11:00", true, false), retained(1, "0253", "12:00", "13:00", false, true),
                retained(1, "0254", "14:00", "15:00", true, false), retained(1, "0255", "16:00", "17:00", true, false));
        PlanningInput in = input(9_000_000L, 2, DA_NANG).withRetained(kept);

        PipelineResult r = run(in, fourPerDay(2, 1), fourPerDay(2, 9), fourPerDay(2, 17));

        assertThat(r.options()).hasSize(3).allSatisfy(o -> {
            List<ScheduledPlan.Activity> dayOne = o.plan().days().get(0).activities();
            assertThat(dayOne).hasSize(5);
            assertThat(kept).allSatisfy(k -> assertThat(dayOne).filteredOn(k::matches).hasSize(1));
        });
        assertThat(r.options()).extracting(o -> perDay(o).get(1)).containsExactlyInAnyOrder(4, 3, 2);
        assertAllValid(in, r);
    }

    @Test
    void tc14_oneFullOption_onePacked_notSplit() {
        PipelineResult r = run(input(9_000_000L, 2, DA_NANG), fourPerDay(2, 1));

        assertThat(r.options()).singleElement().satisfies(o -> {
            assertThat(o.pace()).isEqualTo(OptionPace.PACKED);
            assertThat(perDay(o)).containsExactly(4, 4);
        });
    }

    /** TC-16: ngày 2 đi tàu 923 phút, dài hơn khung 780 phút nên không xếp được nơi nào. */
    @Test
    void tc16_trainLongerThanDay_dayHasNoCap_threePacesKept() {
        PlanningInput in = PlanIntercityLegTest.withIntercity(input(9_000_000L, 2, DA_NANG, HOI_AN),
                TransportMode.TRAIN);
        PlaceService places = fiftySpots();
        PlaceService both = new PlaceService(d -> HOI_AN.equals(d) ? new MockPlaceSource().placesOf(d)
                : places.placesOf(d), mock(DestinationService.class));
        List<OptionChoice> options = IntStream.of(1, 11, 21).mapToObj(first -> new OptionChoice(List.of(
                fourPerDay(1, first).days().get(0),
                new DayChoice(2, List.of(place("0301")), List.of(), List.of(), List.of())))).toList();
        PlanPipeline pipeline = new PlanPipeline(both, req -> new PlannerResponse(options), 15);
        pipeline.setIntercityLegs(new PlanIntercityLegTest.FakeLookup().with(TransportMode.TRAIN, 923, null, "Tàu"));

        PipelineResult r = pipeline.run(in, s -> { }, ids());

        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactlyInAnyOrder(OptionPace.values());
        assertThat(perDay(of(r, OptionPace.PACKED))).containsExactly(4, 0);
        assertThat(perDay(of(r, OptionPace.BALANCED))).containsExactly(3, 0);
        assertThat(perDay(of(r, OptionPace.RELAXED))).containsExactly(2, 0);
        assertAllValid(in, r);
    }

    @Test
    void tc15_sameInput_sameResult() {
        PlanningInput in = input(9_000_000L, 3, DA_NANG);

        assertThat(run(in, fourPerDay(3, 1), fourPerDay(3, 13), fourPerDay(3, 25)))
                .isEqualTo(run(in, fourPerDay(3, 1), fourPerDay(3, 13), fourPerDay(3, 25)));
    }
}
