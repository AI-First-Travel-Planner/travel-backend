package com.aitravelplanner.integrations.routes;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-031 §10 TC-04 — chặng đi bộ ước lượng (FR-T031-3; ADR-E05 sửa 09/12/2026 S10). */
class EstimatedWalkingProviderTest {

    static final BigDecimal LAT_A = new BigDecimal("21.0287");
    static final BigDecimal LNG_A = new BigDecimal("105.8524");
    static final BigDecimal LAT_B = new BigDecimal("21.0300");
    static final BigDecimal LNG_B = new BigDecimal("105.8500");

    final EstimatedWalkingProvider provider = new EstimatedWalkingProvider();

    @Test
    void tc04_straightLineTimesDetour_5kmh_noPolyline() {
        double straight = MockRouteProvider.haversine(21.0287, 105.8524, 21.0300, 105.8500);
        int meters = (int) Math.round(straight * 1.3);
        int seconds = (int) Math.round(meters / (5.0 / 3.6));

        RouteResult r = provider.route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.PEDESTRIAN);

        assertThat(r.status()).isEqualTo(RouteResult.Status.ESTIMATED);
        assertThat(r.meters()).isEqualTo(meters);
        assertThat(r.seconds()).isEqualTo(seconds);
        assertThat(r.polyline5()).isNull();
        assertThat(r.isAvailable()).isFalse();
        assertThat(r.hasDuration()).isTrue();
    }

    @Test
    void tc04_samePoint_zero() {
        RouteResult r = provider.route(LAT_A, LNG_A, LAT_A, LNG_A, RouteProfile.PEDESTRIAN);

        assertThat(r).isEqualTo(RouteResult.estimated(0, 0));
    }

    @Test
    void tc04_vehicleProfile_rejected() {
        assertThatThrownBy(() -> provider.route(LAT_A, LNG_A, LAT_B, LNG_B, RouteProfile.AUTO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sourceAndVersion() {
        assertThat(provider.dataVersion()).isEqualTo("estimate");
        assertThat(provider.sourceName(RouteProfile.PEDESTRIAN)).isEqualTo("Ước lượng theo đường chim bay");
        assertThat(provider.sourceUpdatedAt()).isNull();
    }
}
