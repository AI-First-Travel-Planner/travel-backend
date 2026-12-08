package com.aitravelplanner.routing.application;

import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.routing.persistence.RouteCacheStore;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;

import static com.aitravelplanner.routing.application.RoutingFakes.CLOCK;
import static com.aitravelplanner.routing.application.RoutingFakes.place;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-030 §10 TC-05 — {@code route_cache} (V13) với Postgres thật (FR-T030-4); TASK-031 §10 TC-10. */
@WebLayerTest
class RouteServiceIT {

    @Autowired
    RouteCacheStore store;

    @Autowired
    JdbcTemplate jdbc;

    final Place a = place(1, "21.0287", "105.8524");
    final Place b = place(2, "21.0368", "105.8346");
    RoutingFakes.CountingProvider provider;
    RouteService service;

    @BeforeEach
    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM route_cache");
        provider = new RoutingFakes.CountingProvider(p -> RouteResult.available(614, 3_243, "_p~iF~ps|U"));
        service = new RouteService(provider, store, CLOCK, new BigDecimal("1.5"));
    }

    int rows() {
        return jdbc.queryForObject("SELECT count(*) FROM route_cache", Integer.class);
    }

    @Test
    void secondCall_readsCache_oneRow() {
        RouteResult first = service.route(a, b, RouteProfile.MOTOR_SCOOTER);
        RouteResult second = service.route(a, b, RouteProfile.MOTOR_SCOOTER);

        assertThat(provider.calls).hasSize(1);
        assertThat(second).isEqualTo(first);
        assertThat(rows()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT data_version FROM route_cache", String.class)).isEqualTo("v1");
    }

    @Test
    void newDataVersion_callsAgain_keepsOldRow() {
        service.route(a, b, RouteProfile.AUTO);
        provider.version = "v2";

        service.route(a, b, RouteProfile.AUTO);

        assertThat(provider.calls).hasSize(2);
        assertThat(rows()).isEqualTo(2);
    }

    @Test
    void movedPlace_callsAgain_overwrites() {
        service.route(a, b, RouteProfile.AUTO);
        Place moved = new Place(b.id(), b.destinationId(), b.type(), b.name(),
                new Place.Coordinates(new BigDecimal("21.0400"), new BigDecimal("105.8300")), b.interestTags(),
                null, null, null, null, null, null, null, "test", b.updatedAt());

        service.route(a, moved, RouteProfile.AUTO);
        service.route(a, moved, RouteProfile.AUTO);

        assertThat(provider.calls).hasSize(2);
        assertThat(rows()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT to_lat FROM route_cache", Double.class)).isEqualTo(21.04);
    }

    @Test
    void noRoute_isCached() {
        provider.answer = p -> RouteResult.noRoute();

        assertThat(service.route(a, b, RouteProfile.PEDESTRIAN)).isEqualTo(RouteResult.noRoute());
        assertThat(service.route(a, b, RouteProfile.PEDESTRIAN)).isEqualTo(RouteResult.noRoute());

        assertThat(provider.calls).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT status FROM route_cache", String.class)).isEqualTo("no_route");
    }

    @Test
    void providerDown_notCached() {
        provider.answer = p -> null;

        assertThatThrownBy(() -> service.route(a, b, RouteProfile.AUTO))
                .isInstanceOf(com.aitravelplanner.integrations.routes.RouteUnavailableException.class);
        assertThat(rows()).isZero();
    }

    @Test
    void task031_tc10_estimated_notCached() {
        provider.answer = p -> RouteResult.estimated(720, 1_000);

        assertThat(service.route(a, b, RouteProfile.PEDESTRIAN)).isEqualTo(RouteResult.estimated(720, 1_000));
        assertThat(rows()).isZero();
    }
}
