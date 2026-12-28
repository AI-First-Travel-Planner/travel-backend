package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteProvider;
import com.aitravelplanner.integrations.routes.RouteQuotaExceededException;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlacePrice;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.Place.PriceUnit;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.OptionPace;
import com.aitravelplanner.routing.application.RouteService;
import com.aitravelplanner.routing.application.RoutingFakes;
import com.aitravelplanner.trip.application.DestinationService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.NOW;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.place;
import static com.aitravelplanner.planner.application.PlanPipelineLodgingTest.hotel;
import static com.aitravelplanner.planner.application.PlanPipelineLodgingTest.ticketed;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.assertAllValid;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.fourPerDay;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.of;
import static com.aitravelplanner.planner.application.PlanPipelinePaceTest.perDay;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * TASK-160 §10 TC-09 → TC-15. Đà Nẵng 2 ngày 1 đêm, 2 người, phòng 500.000, vé 100.000/người mỗi nơi. Chưa giảm: nhịp dày
 * 8 nơi = 2.310.000, vừa 6 = 1.870.000, thưa 4 = 1.430.000. Mỗi nơi được thay bằng nơi miễn phí giảm 220.000.
 */
class PlanPipelineBudgetTest {

    /** Nơi AI không chọn (33–50) miễn phí, cách khoảng 11 m với nơi AI chọn. */
    private static List<Place> places(boolean restaurants) {
        List<Place> all = new ArrayList<>(IntStream.rangeClosed(1, 32).mapToObj(PlanPipelineLodgingTest::ticketed)
                .toList());
        IntStream.rangeClosed(33, 50).forEach(n -> {
            Place p = ticketed(n);
            all.add(new Place(p.id(), p.destinationId(), p.type(), p.name(), beside(n * 2 % 32 + 1),
                    p.interestTags(), p.dishes(), p.openingHours(), p.visitDuration(), new PlacePrice(0L,
                    DataStatus.KNOWN, PriceUnit.PER_PERSON, true, "thử", NOW), p.rating(), p.ratingCount(),
                    p.providerUrl(), p.source(), p.updatedAt()));
        });
        all.add(hotel("0282", "Nhà nghỉ", 500_000L, "3.5"));
        if (restaurants) {
            IntStream.rangeClosed(1, 8).forEach(n -> {
                all.add(restaurant("031" + n, "Quán thật " + n, 300_000L, "Bài đánh giá Google Maps"));
                all.add(restaurant("032" + n, "Quán ước tính " + n, 50_000L, "ước tính theo loại địa điểm"));
            });
        }
        return all;
    }

    private static Place.Coordinates beside(int n) {
        Place.Coordinates at = ticketed(n).coordinates();
        return new Place.Coordinates(at.lat().add(new BigDecimal("0.0001")), at.lng());
    }

    private static Place restaurant(String ddss, String name, long vnd, String source) {
        return new Place(place(ddss), DA_NANG, PlaceType.DINING, name, ticketed(10).coordinates(),
                List.of(Interest.FOOD), null, null, null, new PlacePrice(vnd, DataStatus.KNOWN, PriceUnit.PER_PERSON,
                true, source, NOW), null, null, null, "thử", NOW);
    }

    private static PipelineResult run(long budget, boolean restaurants, RouteService routes) {
        List<Place> all = places(restaurants);
        PlaceService service = new PlaceService(d -> DA_NANG.equals(d) ? all : List.of(),
                mock(DestinationService.class));
        PipelineResult r = new PlanPipeline(service, req -> new PlannerResponse(List.of(fourPerDay(2, 1),
                fourPerDay(2, 13), fourPerDay(2, 25))), routes, 15).run(input(budget, 2, DA_NANG), s -> { }, ids());
        assertAllValid(input(budget, 2, DA_NANG), r);
        assertThat(r.options()).extracting(GeneratedOption::rank).containsExactly(1, 2, 3);
        assertThat(r.options()).extracting(GeneratedOption::pace).containsExactly(OptionPace.values());
        return r;
    }

    private static PipelineResult run(long budget) {
        return run(budget, false, null);
    }

    private static long total(PipelineResult r, OptionPace pace) {
        return of(r, pace).costEstimate().totalVnd();
    }

    private static List<String> restaurants(PipelineResult r, OptionPace pace) {
        return of(r, pace).stayChoices().diningByDay().stream().flatMap(List::stream).filter(c -> c.selected())
                .map(c -> c.place().name().replaceAll(" \\d", "")).distinct().toList();
    }

    @Test
    void tc09_overBecauseOfMeals_onlyRestaurantsChange() {
        PipelineResult ample = run(50_000_000L, true, null);
        PipelineResult tight = run(3_000_000L, true, null);

        assertThat(restaurants(ample, OptionPace.BALANCED)).containsExactly("Quán thật");
        assertThat(restaurants(tight, OptionPace.BALANCED)).containsExactly("Quán ước tính");
        assertThat(total(tight, OptionPace.BALANCED)).isEqualTo(2_530_000L);
        assertThat(tight.options()).allSatisfy(o -> assertThat(o.costEstimate().isOverBudget()).isFalse());
        assertThat(tight.options()).extracting(GeneratedOption::plan)
                .isEqualTo(ample.options().stream().map(GeneratedOption::plan).toList());
    }

    @Test
    void tc10_overBecauseOfTickets_cheaperPlacesUntilWithinLimit() {
        PipelineResult ample = run(50_000_000L);
        PipelineResult tight = run(1_700_000L);

        assertThat(total(ample, OptionPace.BALANCED)).isEqualTo(1_870_000L);
        assertThat(total(tight, OptionPace.BALANCED)).isEqualTo(1_650_000L);
        assertThat(total(tight, OptionPace.PACKED)).isEqualTo(1_870_000L); // hạn chi 2.040.000
        assertThat(of(tight, OptionPace.RELAXED).plan()).isEqualTo(of(ample, OptionPace.RELAXED).plan());
        for (OptionPace pace : OptionPace.values()) {
            assertThat(perDay(of(tight, pace))).isEqualTo(perDay(of(ample, pace)));
        }
        assertThat(tight.options()).extracting(o -> o.costEstimate().isOverBudget())
                .containsExactly(true, false, false);
    }

    @Test
    void tc11_packedAt110Percent_unchanged() {
        PipelineResult r = run(2_100_000L);

        assertThat(of(r, OptionPace.PACKED).plan()).isEqualTo(of(run(50_000_000L), OptionPace.PACKED).plan());
        assertThat(of(r, OptionPace.PACKED).costEstimate().isOverBudget()).isTrue();
        assertThat(of(r, OptionPace.PACKED).costEstimate().overBudgetVnd()).isEqualTo(210_000L);
    }

    @Test
    void tc12_packedAt150Percent_reducedTo120() {
        assertThat(total(run(1_540_000L), OptionPace.PACKED)).isEqualTo(1_650_000L); // hạn chi 1.848.000
    }

    @Test
    void tc13_budgetTooLow_optionsStillReturned() {
        PipelineResult r = run(1L);

        assertThat(r.options()).allSatisfy(o -> {
            assertThat(o.costEstimate().isOverBudget()).isTrue();
            assertThat(o.costEstimate().overBudgetVnd()).isEqualTo(o.costEstimate().totalVnd() - 1);
        });
        assertThat(total(r, OptionPace.PACKED)).isLessThan(2_310_000L);
    }

    @Test
    void tc14_routeQuotaReached_placesKept_restaurantsStillChange() {
        PipelineResult ample = run(50_000_000L, true, routesBetweenAiPlaces());
        PipelineResult tight = run(1_700_000L, true, routesBetweenAiPlaces());

        Set<UUID> aiPlaces = IntStream.rangeClosed(1, 32).mapToObj(PlanPipelinePaceTest::spot)
                .collect(Collectors.toSet());
        assertThat(tight.options()).flatExtracting(o -> o.plan().days()).flatExtracting(d -> d.activities())
                .allSatisfy(a -> assertThat(aiPlaces).contains(a.place().id()));
        assertThat(tight.options()).extracting(GeneratedOption::plan)
                .isEqualTo(ample.options().stream().map(GeneratedOption::plan).toList());
        assertThat(restaurants(tight, OptionPace.BALANCED)).containsExactly("Quán ước tính");
    }

    @Test
    void tc15_sameInput_sameResult() {
        assertThat(run(1_540_000L)).isEqualTo(run(1_540_000L));
    }

    /** Chặng giữa các nơi AI chọn 5 phút; hỏi tới nơi khác thì hết hạn mức. */
    private static RouteService routesBetweenAiPlaces() {
        Set<List<BigDecimal>> known = IntStream.rangeClosed(1, 32).mapToObj(n -> ticketed(n).coordinates())
                .map(c -> List.of(c.lat(), c.lng())).collect(Collectors.toSet());
        return RoutingFakes.service(new RouteProvider() {
            @Override
            public RouteResult route(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng,
                                     RouteProfile profile) {
                if (!known.contains(List.of(fromLat, fromLng)) || !known.contains(List.of(toLat, toLng))) {
                    throw new RouteQuotaExceededException("đủ hạn mức");
                }
                return RouteResult.available(200, 1_000, "x");
            }

            @Override
            public String dataVersion() {
                return "v1";
            }

            @Override
            public Instant sourceUpdatedAt() {
                return Instant.EPOCH;
            }
        });
    }
}
