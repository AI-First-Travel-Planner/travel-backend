package com.aitravelplanner.integrations.routes;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-031 §10 TC-05 — chọn nguồn tuyến theo profile (FR-T031-5). */
class ModalRouteProviderTest {

    static final BigDecimal LAT = new BigDecimal("21.0287");
    static final BigDecimal LNG = new BigDecimal("105.8524");

    static final class Named implements RouteProvider {
        final String name;
        final List<RouteProfile> calls = new ArrayList<>();

        Named(String name) {
            this.name = name;
        }

        @Override
        public RouteResult route(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng,
                                 RouteProfile profile) {
            calls.add(profile);
            return RouteResult.estimated(1, 1);
        }

        @Override
        public String dataVersion() {
            return name + "-v";
        }

        @Override
        public Instant sourceUpdatedAt() {
            return name.equals("walk") ? Instant.parse("2026-12-01T00:00:00Z") : null;
        }

        @Override
        public String sourceName(RouteProfile profile) {
            return name;
        }
    }

    @Test
    void tc05_pedestrianToWalking_othersToVehicle() {
        Named vehicle = new Named("vehicle");
        Named walk = new Named("walk");
        ModalRouteProvider p = new ModalRouteProvider(vehicle, walk);

        for (RouteProfile profile : RouteProfile.values()) {
            p.route(LAT, LNG, LAT, LNG, profile);
        }

        assertThat(walk.calls).containsExactly(RouteProfile.PEDESTRIAN);
        assertThat(vehicle.calls).containsExactlyInAnyOrder(RouteProfile.MOTOR_SCOOTER, RouteProfile.AUTO);
        assertThat(p.dataVersion(RouteProfile.PEDESTRIAN)).isEqualTo("walk-v");
        assertThat(p.dataVersion(RouteProfile.AUTO)).isEqualTo("vehicle-v");
        assertThat(p.sourceName(RouteProfile.PEDESTRIAN)).isEqualTo("walk");
        assertThat(p.sourceName(RouteProfile.MOTOR_SCOOTER)).isEqualTo("vehicle");
        assertThat(p.sourceUpdatedAt(RouteProfile.PEDESTRIAN)).hasToString("2026-12-01T00:00:00Z");
        assertThat(p.sourceUpdatedAt(RouteProfile.AUTO)).isNull();
    }

    @Test
    void defaultsForSingleSourceProviders() {
        MockRouteProvider mock = new MockRouteProvider();

        assertThat(mock.dataVersion(RouteProfile.AUTO)).isEqualTo("mock");
        assertThat(mock.sourceName(RouteProfile.PEDESTRIAN)).isEqualTo("OpenStreetMap (Valhalla)");
    }
}
