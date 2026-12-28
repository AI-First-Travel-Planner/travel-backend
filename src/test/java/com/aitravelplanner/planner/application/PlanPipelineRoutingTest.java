package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.ai.MockPlannerModel;
import com.aitravelplanner.integrations.routes.EstimatedWalkingProvider;
import com.aitravelplanner.integrations.routes.MockRouteProvider;
import com.aitravelplanner.integrations.routes.ModalRouteProvider;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.IntracityLeg;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.ScheduledPlan;
import com.aitravelplanner.routing.application.RouteService;
import com.aitravelplanner.routing.application.RoutingFakes;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeService;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * TASK-030 §10 TC-10, TC-11 — chặng nội thành trong phương án (FR-T030-7 → FR-T030-9). TASK-031 §10 TC-08 — nguồn
 * chặng theo phương tiện.
 */
class PlanPipelineRoutingTest {

    static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();

    static PlanningInput motorbike(PlanningInput in) {
        return withMode(in, TransportMode.MOTORBIKE);
    }

    static PlanningInput withMode(PlanningInput in, TransportMode mode) {
        return new PlanningInput(in.tripId(), in.destinations(), in.startDate(), in.endDate(), in.timezone(),
                in.budgetVnd(), in.departureTime(), in.returnTime(), in.createdAt(), in.createdAtLocal(),
                in.travelerCountUsed(), in.isTravelerCountAssumed(), in.interests(), in.usePopularPlaces(),
                mode, in.retained());
    }

    @Test
    void tc10_eachAdjacentPair_oneIntracityLeg_gapAtLeastLeg() {
        RouteService routes = RoutingFakes.service(new MockRouteProvider());
        PlanningInput in = motorbike(input(9_000_000L, 2, DA_NANG));

        PipelineResult r = new PlanPipeline(placeService(), new MockPlannerModel(), routes, 15).run(in, s -> { }, ids());

        assertThat(r.options()).isNotEmpty();
        for (GeneratedOption o : r.options()) {
            for (int i = 0; i < o.plan().days().size(); i++) {
                List<ScheduledPlan.Activity> acts = o.plan().days().get(i).activities().stream()
                        .sorted(Comparator.comparing(ScheduledPlan.Activity::startTime)).toList();
                List<IntracityLeg> legs = o.intracityLegsOfDay(i);
                assertThat(legs).hasSize(Math.max(0, acts.size() - 1));
                for (int k = 0; k < legs.size(); k++) {
                    IntracityLeg leg = legs.get(k);
                    assertThat(leg.fromActivityId()).isEqualTo(acts.get(k).id());
                    assertThat(leg.toActivityId()).isEqualTo(acts.get(k + 1).id());
                    assertThat(leg.transportMode()).isEqualTo(TransportMode.MOTORBIKE);
                    assertThat(leg.sourceName()).isEqualTo("OpenStreetMap (Valhalla)");
                    if (leg.routeAvailable()) {
                        assertThat(leg.durationMinutes()).isNotNull();
                        assertThat(leg.distanceMeters()).isNotNull();
                        long gap = Duration.between(acts.get(k).endTime(), acts.get(k + 1).startTime()).toMinutes();
                        assertThat(gap).isGreaterThanOrEqualTo(leg.durationMinutes());
                    } else {
                        assertThat(leg.durationMinutes()).isNull();
                    }
                }
            }
        }
        long legCount = r.options().stream().flatMap(o -> o.intracityLegs().stream()).mapToLong(List::size).sum();
        assertThat(legCount).isPositive();
    }

    @Test
    void tc10_snapshot_hasIntracityLegsWithAllFields() throws Exception {
        RouteService routes = RoutingFakes.service(new MockRouteProvider());
        PlanningInput in = motorbike(input(9_000_000L, 2, DA_NANG));
        GeneratedOption option = new PlanPipeline(placeService(), new MockPlannerModel(), routes, 15)
                .run(in, s -> { }, ids()).options().get(0);
        Map<UUID, com.aitravelplanner.place.domain.Place> places = placeService().placesOf(DA_NANG).stream()
                .collect(Collectors.toMap(com.aitravelplanner.place.domain.Place::id, p -> p));

        JsonNode root = JSON.readTree(new PlanOptionSnapshotFactory(JSON).toJson(option, in, places));

        JsonNode legs = root.get("days").get(0).get("legs");
        assertThat(legs).isNotEmpty();
        JsonNode leg = legs.get(0);
        assertThat(leg.get("scope").asText()).isEqualTo("intracity");
        assertThat(leg.get("transportMode").asText()).isEqualTo("motorbike");
        assertThat(leg.get("fromDestinationId").asText()).isEqualTo(DA_NANG.toString());
        assertThat(leg.get("toDestinationId").asText()).isEqualTo(DA_NANG.toString());
        assertThat(leg.get("cost").get("status").asText()).isEqualTo("unknown");
        assertThat(leg.get("source").get("isEstimate").asBoolean()).isTrue();
        assertThat(leg.get("source").get("name").asText()).isEqualTo("OpenStreetMap (Valhalla)");
        if (leg.get("routeStatus").asText().equals("available")) {
            assertThat(leg.get("duration").get("status").asText()).isEqualTo("known");
            assertThat(leg.get("duration").get("minutes").asInt()).isPositive();
            assertThat(leg.get("distance").get("meters").asInt()).isPositive();
        }
    }

    /** TASK-032 TC-02: chặng có tuyến mang đường vẽ của chính kết quả tuyến vào bản chụp; chặng không có ⇒ {@code null}. */
    @Test
    void task032_tc02_snapshotLegsCarryPolylineOfSameResult() throws Exception {
        RouteService routes = RoutingFakes.service(new MockRouteProvider());
        PlanningInput in = motorbike(input(9_000_000L, 2, DA_NANG));
        GeneratedOption option = new PlanPipeline(placeService(), new MockPlannerModel(), routes, 15)
                .run(in, s -> { }, ids()).options().get(0);
        Map<UUID, com.aitravelplanner.place.domain.Place> places = placeService().placesOf(DA_NANG).stream()
                .collect(Collectors.toMap(com.aitravelplanner.place.domain.Place::id, p -> p));

        JsonNode root = JSON.readTree(new PlanOptionSnapshotFactory(JSON).toJson(option, in, places));

        List<JsonNode> legs = new java.util.ArrayList<>();
        root.get("days").forEach(d -> d.get("legs").forEach(legs::add));
        assertThat(legs).isNotEmpty().allSatisfy(l -> assertThat(l.has("encodedPolyline")).isTrue());
        assertThat(legs).anySatisfy(l -> {
            assertThat(l.get("routeStatus").asText()).isEqualTo("available");
            assertThat(l.get("encodedPolyline").asText()).isNotBlank();
        });
        assertThat(legs).filteredOn(l -> l.get("routeStatus").asText().equals("unavailable"))
                .allSatisfy(l -> assertThat(l.get("encodedPolyline").isNull()).isTrue());
        List<IntracityLeg> domain = option.intracityLegs().stream().flatMap(List::stream).toList();
        assertThat(domain).filteredOn(l -> l.distanceMeters() != null && l.distanceMeters() > 0 && l.routeAvailable())
                .isNotEmpty().allSatisfy(l -> assertThat(l.encodedPolyline()).isNotBlank());
    }

    @Test
    void task032_tc02_providerDown_noPolyline() {
        RoutingFakes.CountingProvider down = new RoutingFakes.CountingProvider(p -> (RouteResult) null);
        PipelineResult r = new PlanPipeline(placeService(), new MockPlannerModel(), RoutingFakes.service(down), 15)
                .run(motorbike(input(9_000_000L, 2, DA_NANG)), s -> { }, ids());

        assertThat(r.options().stream().flatMap(o -> o.intracityLegs().stream()).flatMap(List::stream).toList())
                .isNotEmpty().allSatisfy(l -> assertThat(l.encodedPolyline()).isNull());
    }

    @Test
    void tc11_providerDown_allLegsUnavailable_stopsAfterThreePairs_optionsStillCreated() {
        RoutingFakes.CountingProvider down = new RoutingFakes.CountingProvider(p -> (RouteResult) null);
        RouteService routes = RoutingFakes.service(down);

        PipelineResult r = new PlanPipeline(placeService(), new MockPlannerModel(), routes, 15)
                .run(motorbike(input(9_000_000L, 2, DA_NANG)), s -> { }, ids());

        assertThat(r.options()).isNotEmpty();
        List<IntracityLeg> all = r.options().stream().flatMap(o -> o.intracityLegs().stream())
                .flatMap(List::stream).toList();
        assertThat(all).isNotEmpty().allSatisfy(l -> {
            assertThat(l.routeAvailable()).isFalse();
            assertThat(l.durationMinutes()).isNull();
            assertThat(l.distanceMeters()).isNull();
        });
        assertThat(down.calls).hasSize(6);
    }

    @Test
    void withoutRouteService_noIntracityLegs_asBefore() {
        PipelineResult r = new PlanPipeline(placeService(), new MockPlannerModel(), 15)
                .run(input(9_000_000L, 2, DA_NANG), s -> { }, ids());

        assertThat(r.options()).allSatisfy(o -> assertThat(o.intracityLegs()).isEmpty());
    }

    /** Nguồn xe giả mang tên, phiên bản của Vietmap; không gọi mạng. */
    static final class FakeVietmap extends MockRouteProvider {
        @Override
        public String dataVersion() {
            return "vietmap-route-v4";
        }

        @Override
        public String sourceName(com.aitravelplanner.integrations.routes.RouteProfile profile) {
            return "Vietmap";
        }
    }

    static List<IntracityLeg> legsWith(TransportMode mode) {
        RouteService routes = RoutingFakes.service(new ModalRouteProvider(new FakeVietmap(),
                new EstimatedWalkingProvider()));
        PipelineResult r = new PlanPipeline(placeService(), new MockPlannerModel(), routes, 15)
                .run(withMode(input(9_000_000L, 2, DA_NANG), mode), s -> { }, ids());
        assertThat(r.options()).isNotEmpty();
        return r.options().stream().flatMap(o -> o.intracityLegs().stream()).flatMap(List::stream).toList();
    }

    @Test
    void task031_tc08_vehicleLegs_sourceVietmap() {
        assertThat(legsWith(TransportMode.MOTORBIKE)).isNotEmpty().allSatisfy(l -> {
            assertThat(l.sourceName()).isEqualTo("Vietmap");
            assertThat(l.sourceUpdatedAt()).isNull();
        });
    }

    @Test
    void task031_tc08_walkingLegs_estimated_unavailableWithTimes() {
        List<IntracityLeg> legs = legsWith(TransportMode.WALKING);
        assertThat(legs).isNotEmpty().allSatisfy(l -> {
            assertThat(l.sourceName()).isEqualTo("Ước lượng theo đường chim bay");
            assertThat(l.routeAvailable()).isFalse();
        });
        // địa điểm thiếu toạ độ ⇒ chặng chưa xác định (FR-T030-9); còn lại có thời gian, khoảng cách ước lượng
        assertThat(legs).anySatisfy(l -> {
            assertThat(l.durationMinutes()).isNotNull();
            assertThat(l.distanceMeters()).isNotNull();
        });
    }
}
