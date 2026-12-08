package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.ai.MockPlannerModel;
import com.aitravelplanner.integrations.routes.MockRouteProvider;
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

/** TASK-030 §10 TC-10, TC-11 — chặng nội thành trong phương án (FR-T030-7 → FR-T030-9). */
class PlanPipelineRoutingTest {

    static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();

    static PlanningInput motorbike(PlanningInput in) {
        return new PlanningInput(in.tripId(), in.destinations(), in.startDate(), in.endDate(), in.timezone(),
                in.budgetVnd(), in.departureTime(), in.returnTime(), in.createdAt(), in.createdAtLocal(),
                in.travelerCountUsed(), in.isTravelerCountAssumed(), in.interests(), in.usePopularPlaces(),
                TransportMode.MOTORBIKE, in.retained());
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

    @Test
    void tc11_providerDown_allLegsUnavailable_oneCall_optionsStillCreated() {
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
        assertThat(down.calls).hasSize(1);
    }

    @Test
    void withoutRouteService_noIntracityLegs_asBefore() {
        PipelineResult r = new PlanPipeline(placeService(), new MockPlannerModel(), 15)
                .run(input(9_000_000L, 2, DA_NANG), s -> { }, ids());

        assertThat(r.options()).allSatisfy(o -> assertThat(o.intracityLegs()).isEmpty());
    }
}
