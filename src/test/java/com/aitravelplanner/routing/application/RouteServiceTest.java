package com.aitravelplanner.routing.application;

import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.place.domain.Place;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static com.aitravelplanner.routing.application.RoutingFakes.CLOCK;
import static com.aitravelplanner.routing.application.RoutingFakes.place;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-030 §10 TC-06 — hệ số hiệu chỉnh (FR-T030-5); TC-05 phần không cần CSDL. */
class RouteServiceTest {

    final RoutingFakes.CountingProvider provider =
            new RoutingFakes.CountingProvider(p -> RouteResult.available(600, 3_000, "_p~iF~ps|U"));
    final RouteService service = RoutingFakes.service(provider);

    @Test
    void tc06_scooterAndAuto_timesFactor_roundUp_walkingNot() {
        assertThat(service.minutes(600, RouteProfile.MOTOR_SCOOTER)).isEqualTo(15);
        assertThat(service.minutes(600, RouteProfile.AUTO)).isEqualTo(15);
        assertThat(service.minutes(601, RouteProfile.AUTO)).isEqualTo(16);
        assertThat(service.minutes(601, RouteProfile.PEDESTRIAN)).isEqualTo(11);
        assertThat(service.minutes(0, RouteProfile.AUTO)).isZero();
    }

    @Test
    void factorFromConfig() {
        RouteService one = new RouteService(provider, new RoutingFakes.MemoryCache(), CLOCK, BigDecimal.ONE);

        assertThat(one.minutes(600, RouteProfile.MOTOR_SCOOTER)).isEqualTo(10);
        assertThatThrownBy(() -> new RouteService(provider, new RoutingFakes.MemoryCache(), CLOCK, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tc05_secondCall_fromCache_metersNotScaled() {
        Place a = place(1, "21.0287", "105.8524");
        Place b = place(2, "21.0368", "105.8346");

        RouteResult first = service.route(a, b, RouteProfile.MOTOR_SCOOTER);
        RouteResult second = service.route(a, b, RouteProfile.MOTOR_SCOOTER);

        assertThat(provider.calls).hasSize(1);
        assertThat(second).isEqualTo(first);
        assertThat(second.meters()).isEqualTo(3_000);
        service.route(b, a, RouteProfile.MOTOR_SCOOTER);
        service.route(a, b, RouteProfile.PEDESTRIAN);
        assertThat(provider.calls).hasSize(3);
    }
}
