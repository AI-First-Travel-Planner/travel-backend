package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlacePrice;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.Place.PriceUnit;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.OptionPace;
import com.aitravelplanner.trip.application.DestinationService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.NOW;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.place;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.attraction;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.fourPerDay;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.of;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.spot;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * TASK-157 §10 TC-08, TC-09 — nơi ở theo ngân sách, xét riêng từng phương án. Đà Nẵng 2 ngày 1 đêm, 2 người, vé
 * 100.000/người mỗi nơi, không có quán ăn. Nhịp dày 8 nơi (1.600.000), vừa 6 (1.200.000), thưa 4 (800.000).
 */
class PlanPipelineLodgingTest {

    static Place ticketed(int n) {
        Place p = attraction(spot(n), 16.04 + 0.003 * (n % 7), 108.20 + 0.004 * (n / 7), 60, List.of(Interest.NATURE));
        return new Place(p.id(), p.destinationId(), p.type(), p.name(), p.coordinates(), p.interestTags(), p.dishes(),
                p.openingHours(), p.visitDuration(), new PlacePrice(100_000L, DataStatus.KNOWN, PriceUnit.PER_PERSON,
                true, "thử", NOW), p.rating(), p.ratingCount(), p.providerUrl(), p.source(), p.updatedAt());
    }

    static Place hotel(String ddss, String name, long vnd, String rating) {
        return new Place(place(ddss), DA_NANG, PlaceType.LODGING, name, ticketed(1).coordinates(), List.of(), null, null,
                null, new PlacePrice(vnd, DataStatus.KNOWN, PriceUnit.PER_ROOM_NIGHT, true, "thử", NOW),
                new BigDecimal(rating), 10, null, "thử", NOW);
    }

    static PipelineResult run(long budget) {
        List<Place> all = new ArrayList<>(IntStream.rangeClosed(1, 50).mapToObj(PlanPipelineLodgingTest::ticketed)
                .toList());
        all.add(hotel("0281", "Khách sạn 4 sao", 1_000_000L, "4.5"));
        all.add(hotel("0282", "Nhà nghỉ", 500_000L, "3.5"));
        PlaceService places = new PlaceService(d -> DA_NANG.equals(d) ? all : List.of(),
                mock(DestinationService.class));
        return new PlanPipeline(places, req -> new PlannerResponse(List.of(fourPerDay(2, 1), fourPerDay(2, 13),
                fourPerDay(2, 25))), 15).run(input(budget, 2, DA_NANG), s -> { }, ids());
    }

    static List<String> lodging(PipelineResult r, OptionPace pace) {
        return of(r, pace).stayChoices().lodging().get(0).choices().stream().map(Place::name).toList();
    }

    @Test
    void tc08_onlyPackedCannotAffordHotel_choosesPerOption_planUnchanged() {
        // Dày + khách sạn: 2.600.000 × 1,1 = 2.860.000 vượt; vừa + khách sạn: 2.420.000 vừa.
        PipelineResult tight = run(2_500_000L);
        PipelineResult ample = run(50_000_000L);

        assertThat(lodging(tight, OptionPace.PACKED)).containsExactly("Nhà nghỉ", "Khách sạn 4 sao");
        assertThat(lodging(tight, OptionPace.BALANCED)).containsExactly("Khách sạn 4 sao", "Nhà nghỉ");
        assertThat(lodging(tight, OptionPace.RELAXED)).containsExactly("Khách sạn 4 sao", "Nhà nghỉ");
        assertThat(tight.options()).allSatisfy(o -> assertThat(o.costEstimate().isOverBudget()).isFalse());
        assertThat(of(tight, OptionPace.PACKED).costEstimate().totalVnd()).isEqualTo(2_310_000L);
        assertThat(ample.options()).allSatisfy(o -> assertThat(o.stayChoices().lodging().get(0).choices().get(0)
                .name()).isEqualTo("Khách sạn 4 sao"));
        assertThat(tight.options()).extracting(GeneratedOption::rank).containsExactly(1, 2, 3);
        assertThat(tight.options()).extracting(GeneratedOption::pace)
                .isEqualTo(ample.options().stream().map(GeneratedOption::pace).toList());
        assertThat(tight.options()).extracting(GeneratedOption::plan)
                .isEqualTo(ample.options().stream().map(GeneratedOption::plan).toList());
    }

    @Test
    void tc09_sameInput_sameResult() {
        assertThat(run(2_500_000L)).isEqualTo(run(2_500_000L));
    }
}
