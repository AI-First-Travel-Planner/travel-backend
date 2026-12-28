package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteProvider;
import com.aitravelplanner.integrations.routes.RouteQuotaExceededException;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.integrations.routes.RouteUnavailableException;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.application.PlanPipelineDiversityTest.Script;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.OptionDiversity;
import com.aitravelplanner.planner.domain.OptionPace;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.routing.application.RouteService;
import com.aitravelplanner.routing.application.RoutingFakes;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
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

    /** Nguồn tuyến trả 5 phút cho mọi chặng giữa 8 nơi của {@link #NESTED}; hỏi tới nơi khác ⇒ {@code failure}. */
    private static RouteService routesOnlyBetweenNested(RuntimeException failure) {
        Set<List<BigDecimal>> known = fiftySpots().placesOf(DA_NANG).stream()
                .filter(p -> IntStream.rangeClosed(1, 8).anyMatch(n -> spot(n).equals(p.id())))
                .map(p -> List.of(p.coordinates().lat(), p.coordinates().lng())).collect(Collectors.toSet());
        return RoutingFakes.service(new RouteProvider() {
            @Override
            public RouteResult route(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng,
                                     RouteProfile profile) {
                if (!known.contains(List.of(fromLat, fromLng)) || !known.contains(List.of(toLat, toLng))) {
                    throw failure;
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

    /** TC-16: bỏ lần thay đang thử, không thay thêm, chặng đang có giờ thật giữ nguyên. */
    @Test
    void tc16_routeSourceFailsWhileSwapping_scheduleKept_legsStillKnown() {
        for (RuntimeException failure : List.of(new RouteQuotaExceededException("đủ hạn mức"),
                new RouteUnavailableException("http 503"))) {
            PlanPipeline pipeline = new PlanPipeline(fiftySpots(), new Script(() -> NESTED),
                    routesOnlyBetweenNested(failure), 15);

            PipelineResult r = pipeline.run(TWO_DAYS, s -> { }, ids());

            assertThat(r.options()).hasSize(3);
            assertThat(r.options()).flatExtracting(PlanPipelineDuplicateTest::placesOf)
                    .isSubsetOf(IntStream.rangeClosed(1, 8).mapToObj(PlanPipelinePaceTest::spot).toList());
            assertThat(r.options().stream().flatMap(o -> o.intracityLegs().stream()).flatMap(List::stream))
                    .hasSizeGreaterThanOrEqualTo(8).allSatisfy(leg -> assertThat(leg.durationMinutes()).isNotNull());
            assertAllValid(TWO_DAYS, r);
        }
    }

    /** Nguồn tuyến trả 5 phút cho mọi chặng, riêng chặng chạm {@code broken} thì luôn lỗi. */
    private static RouteService routesFailingAt(Place broken) {
        return RoutingFakes.service(new RouteProvider() {
            @Override
            public RouteResult route(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng,
                                     RouteProfile profile) {
                if (broken != null && (broken.coordinates().equals(new Place.Coordinates(fromLat, fromLng))
                        || broken.coordinates().equals(new Place.Coordinates(toLat, toLng)))) {
                    throw new RouteUnavailableException("ERROR_UNKNOWN");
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

    private static PipelineResult runNested(RouteService routes) {
        return new PlanPipeline(fiftySpots(), new Script(() -> NESTED), routes, 15).run(TWO_DAYS, s -> { }, ids());
    }

    /** BUG-014: nơi thay có chặng lỗi thì thử nơi khác, không ngừng thay và không để chặng thành chưa xác định. */
    @Test
    void bug014_oneReplacementHasFailedLeg_anotherPlaceTaken_legsStillKnown() {
        Set<UUID> nested = IntStream.rangeClosed(1, 8).mapToObj(PlanPipelinePaceTest::spot)
                .collect(Collectors.toSet());
        UUID firstTaken = runNested(routesFailingAt(null)).options().stream().flatMap(o -> placesOf(o).stream())
                .filter(id -> !nested.contains(id)).findFirst().orElseThrow();
        Place broken = fiftySpots().placesOf(DA_NANG).stream().filter(p -> p.id().equals(firstTaken)).findFirst()
                .orElseThrow();

        PipelineResult r = runNested(routesFailingAt(broken));

        assertThat(r.options()).hasSize(3);
        assertThat(r.options()).flatExtracting(PlanPipelineDuplicateTest::placesOf).doesNotContain(firstTaken);
        assertThat(reusingPairs(r)).isZero();
        assertThat(r.options().stream().flatMap(o -> o.intracityLegs().stream()).flatMap(List::stream))
                .isNotEmpty().allSatisfy(leg -> assertThat(leg.durationMinutes()).isNotNull());
        assertAllValid(TWO_DAYS, r);
    }

    private static Place openAt(Place p, LocalTime opens, LocalTime closes) {
        List<Place.DayHours> weekly = IntStream.rangeClosed(1, 7).mapToObj(d -> new Place.DayHours(d, false,
                List.of(new Place.Period(opens, closes)))).toList();
        return new Place(p.id(), p.destinationId(), p.type(), p.name(), p.coordinates(), p.interestTags(), p.dishes(),
                new Place.OpeningHours(p.openingHours().status(), weekly, List.of(), p.source(), p.updatedAt()),
                p.visitDuration(), p.price(), p.rating(), p.ratingCount(), p.providerUrl(), p.source(), p.updatedAt());
    }
}
