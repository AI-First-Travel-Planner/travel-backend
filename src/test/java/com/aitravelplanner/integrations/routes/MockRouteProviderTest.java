package com.aitravelplanner.integrations.routes;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-030 §10 TC-04 — mock tất định (FR-T030-3). */
class MockRouteProviderTest {

    static final BigDecimal LAT_A = new BigDecimal("21.0287");
    static final BigDecimal LNG_A = new BigDecimal("105.8524");
    static final BigDecimal LAT_B = new BigDecimal("21.0368");
    static final BigDecimal LNG_B = new BigDecimal("105.8346");

    final MockRouteProvider mock = new MockRouteProvider();

    @Test
    void samePairTwice_sameResult_walkingSlowerThanScooter() {
        RouteResult a = mock.route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.MOTOR_SCOOTER);
        RouteResult b = mock.route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.MOTOR_SCOOTER);
        RouteResult walk = mock.route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.PEDESTRIAN);

        assertThat(a).isEqualTo(b);
        assertThat(a.isAvailable()).isTrue();
        // chim bay ≈ 2.070 m × 1,3 ≈ 2.690 m; 24 km/h ≈ 403 giây
        assertThat(a.meters()).isBetween(2_600, 2_800);
        assertThat(a.seconds()).isBetween(390, 420);
        assertThat(walk.meters()).isEqualTo(a.meters());
        assertThat(walk.seconds()).isGreaterThan(a.seconds() * 4);
        assertThat(Polyline.decode(a.polyline5())).hasSize(2);
        assertThat(mock.dataVersion()).isEqualTo("mock");
    }

    @Test
    void sameCoordinates_zero() {
        RouteResult r = mock.route(LAT_A, LNG_A, LAT_A, LNG_A, RouteProfile.AUTO);

        assertThat(r.meters()).isZero();
        assertThat(r.seconds()).isZero();
    }
}
