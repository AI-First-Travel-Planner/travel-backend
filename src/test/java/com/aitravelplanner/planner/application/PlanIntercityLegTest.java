package com.aitravelplanner.planner.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.ai.MockPlannerModel;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.routing.application.IntercityLegLookup;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.HOI_AN;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeService;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-036 §10 TC-01 → TC-06 — chặng {@code intercity} của phương án đọc bảng chặng liên tỉnh. */
class PlanIntercityLegTest {

    static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    static final Instant UPDATED = Instant.parse("2026-12-08T17:00:00Z");

    /** Bảng giả: chỉ ĐN → Hội An theo các phương tiện đã cho; ghi lại phương tiện được tra. */
    static final class FakeLookup extends IntercityLegLookup {
        final Map<TransportMode, IntercityLegLookup.Leg> rows = new LinkedHashMap<>();
        final List<TransportMode> asked = new ArrayList<>();

        FakeLookup() {
            super(null);
        }

        FakeLookup with(TransportMode mode, int minutes, Integer meters, String source) {
            rows.put(mode, new Leg(DA_NANG, HOI_AN, mode, minutes, meters, source, UPDATED));
            return this;
        }

        @Override
        public Map<Pair, Leg> find(TransportMode mode, Collection<UUID> destinationIds) {
            asked.add(mode);
            Leg l = rows.get(mode);
            return l == null ? Map.of() : Map.of(new Pair(l.fromDestinationId(), l.toDestinationId()), l);
        }
    }

    static PlanningInput withIntercity(PlanningInput in, TransportMode mode) {
        return new PlanningInput(in.tripId(), in.destinations(), in.startDate(), in.endDate(), in.timezone(),
                in.budgetVnd(), in.departureTime(), in.returnTime(), in.createdAt(), in.createdAtLocal(),
                in.travelerCountUsed(), in.isTravelerCountAssumed(), in.interests(), in.usePopularPlaces(),
                in.transportMode(), in.retained(), mode);
    }

    record Run(GeneratedOption option, JsonNode day3, JsonNode leg) {
    }

    static Run run(TransportMode mode, FakeLookup lookup) throws Exception {
        PlanningInput in = withIntercity(input(9_000_000L, 3, DA_NANG, HOI_AN), mode);
        PlanPipeline pipeline = new PlanPipeline(placeService(), new MockPlannerModel(), 15);
        pipeline.setIntercityLegs(lookup);
        GeneratedOption option = pipeline.run(in, s -> { }, ids()).options().get(0);
        Map<UUID, Place> places = new LinkedHashMap<>();
        new MockPlaceSource().placesOf(DA_NANG).forEach(p -> places.put(p.id(), p));
        new MockPlaceSource().placesOf(HOI_AN).forEach(p -> places.put(p.id(), p));
        JsonNode day3 = JSON.readTree(new PlanOptionSnapshotFactory(JSON).toJson(option, in, places))
                .get("days").get(2);
        assertThat(day3.get("isIntercityTravelDay").asBoolean()).isTrue();
        return new Run(option, day3, day3.get("legs").get(0));
    }

    @Test
    void tc01_rowFound_legCarriesModeMinutesMetersSource() throws Exception {
        Run r = run(TransportMode.PLANE, new FakeLookup().with(TransportMode.PLANE, 45, 30_000, "Danang Hoian Trips"));

        assertThat(r.leg.get("scope").asText()).isEqualTo("intercity");
        assertThat(r.leg.get("transportMode").asText()).isEqualTo("plane");
        assertThat(r.leg.get("duration").get("minutes").asInt()).isEqualTo(45);
        assertThat(r.leg.get("duration").get("status").asText()).isEqualTo("known");
        assertThat(r.leg.get("distance").get("meters").asInt()).isEqualTo(30_000);
        assertThat(r.leg.get("distance").get("status").asText()).isEqualTo("known");
        assertThat(r.leg.get("cost").get("status").asText()).isEqualTo("unknown");
        assertThat(r.leg.get("source").get("name").asText()).isEqualTo("Danang Hoian Trips");
        assertThat(r.leg.get("source").get("isEstimate").asBoolean()).isTrue();
        assertThat(r.leg.get("source").get("updatedAt").asText()).isEqualTo("2026-12-08T17:00:00Z");
        assertThat(r.leg.get("routeStatus").asText()).isEqualTo("unavailable");
    }

    @Test
    void tc01b_rowWithoutMeters_distanceUnknown() throws Exception {
        Run r = run(TransportMode.COACH, new FakeLookup().with(TransportMode.COACH, 60, null, "Nhà xe"));

        assertThat(r.leg.get("duration").get("minutes").asInt()).isEqualTo(60);
        assertThat(r.leg.get("distance").get("meters").isNull()).isTrue();
        assertThat(r.leg.get("distance").get("status").asText()).isEqualTo("unknown");
    }

    @Test
    void tc02_tc05_modeChosenButNoRow_keepsModeUnknown_noOtherMode() throws Exception {
        FakeLookup lookup = new FakeLookup().with(TransportMode.PLANE, 45, 30_000, "Danang Hoian Trips");
        Run r = run(TransportMode.TRAIN, lookup);

        assertThat(lookup.asked).containsOnly(TransportMode.TRAIN);
        assertThat(r.leg.get("transportMode").asText()).isEqualTo("train");
        assertThat(r.leg.get("duration").get("minutes").isNull()).isTrue();
        assertThat(r.leg.get("duration").get("status").asText()).isEqualTo("unknown");
        assertThat(r.leg.get("distance").get("status").asText()).isEqualTo("unknown");
        assertThat(r.leg.get("source").get("name").asText()).isEqualTo("Chưa có dữ liệu chặng liên tỉnh");
        assertThat(r.leg.get("source").get("updatedAt").isNull()).isTrue();
    }

    @Test
    void tc03_tc06_noIntercityTransport_asBefore_noLookup() throws Exception {
        FakeLookup lookup = new FakeLookup().with(TransportMode.PLANE, 45, 30_000, "Danang Hoian Trips");
        Run r = run(null, lookup);

        assertThat(lookup.asked).isEmpty();
        assertThat(r.leg.get("transportMode").isNull()).isTrue();
        assertThat(r.leg.get("duration").get("status").asText()).isEqualTo("unknown");
        assertThat(r.leg.get("source").get("name").asText()).isEqualTo("Chưa có dữ liệu tuyến");
    }

    @Test
    void tc04_firstActivityOfTravelDayStartsAfterLegMinutes() throws Exception {
        Run known = run(TransportMode.PLANE, new FakeLookup().with(TransportMode.PLANE, 200, null, "Nguồn"));
        Run unknown = run(TransportMode.TRAIN, new FakeLookup());

        LocalTime knownFirst = LocalTime.parse(known.day3.get("activities").get(0).get("startTime").asText());
        LocalTime unknownFirst = LocalTime.parse(unknown.day3.get("activities").get(0).get("startTime").asText());
        // Thiếu phút ⇒ khoảng đệm 15 phút (OQ-BE-03); có phút ⇒ lùi đúng 200 phút từ cùng giờ bắt đầu ngày.
        assertThat(knownFirst).isEqualTo(unknownFirst.minusMinutes(15).plusMinutes(200));
    }
}
