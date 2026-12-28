package com.aitravelplanner.routing.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteQuotaExceededException;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.place.domain.Place;
import org.junit.jupiter.api.Test;

import java.util.function.Function;

import static com.aitravelplanner.routing.application.RoutingFakes.place;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * TASK-030 §10 TC-07 — phương tiện chặng (FR-T030-6, OQ-BE-11(b)), thiếu dữ liệu (FR-T030-9). TASK-031 §10 TC-07 —
 * đi bộ ước lượng, lỗi theo từng nguồn.
 */
class JobRoutesTest {

    static final Place A = place(1, "21.0287", "105.8524");
    static final Place B = place(2, "21.0368", "105.8346");
    static final Place NO_COORD = place(3, null, null);

    static RouteResult ok(int seconds, int meters) {
        return RouteResult.available(seconds, meters, "_p~iF~ps|U");
    }

    static JobRoutes job(RoutingFakes.CountingProvider p, TransportMode mode) {
        return RoutingFakes.service(p).forJob(mode);
    }

    static RoutingFakes.CountingProvider provider(Function<RouteProfile, RouteResult> f) {
        return new RoutingFakes.CountingProvider(f);
    }

    @Test
    void fixedModes_useTheirProfile() {
        RoutingFakes.CountingProvider p = provider(prof -> ok(600, 2_000));

        assertThat(job(p, TransportMode.WALKING).leg(A, B))
                .isEqualTo(new JobRoutes.Leg(TransportMode.WALKING, 10, 2_000, true));
        assertThat(job(p, TransportMode.MOTORBIKE).leg(A, B))
                .isEqualTo(new JobRoutes.Leg(TransportMode.MOTORBIKE, 15, 2_000, true));
        assertThat(job(p, TransportMode.TAXI_RIDE_HAILING).leg(A, B).mode())
                .isEqualTo(TransportMode.TAXI_RIDE_HAILING);
        assertThat(job(p, TransportMode.PRIVATE_CAR).leg(A, B).mode()).isEqualTo(TransportMode.PRIVATE_CAR);
        assertThat(p.calls).containsExactly(RouteProfile.PEDESTRIAN, RouteProfile.MOTOR_SCOOTER, RouteProfile.AUTO,
                RouteProfile.AUTO);
    }

    @Test
    void noIntracityMode_walkUnder1000m() {
        RoutingFakes.CountingProvider p = provider(prof -> ok(720, 999));

        assertThat(job(p, TransportMode.TRAIN).leg(A, B))
                .isEqualTo(new JobRoutes.Leg(TransportMode.WALKING, 12, 999, true));
        assertThat(p.calls).containsExactly(RouteProfile.PEDESTRIAN);
    }

    @Test
    void noMode_walk1000mOrMore_taxiByAuto() {
        RoutingFakes.CountingProvider p = provider(prof -> prof == RouteProfile.PEDESTRIAN ? ok(720, 1_000)
                : ok(200, 1_100));

        assertThat(job(p, null).leg(A, B)).isEqualTo(new JobRoutes.Leg(TransportMode.TAXI_RIDE_HAILING, 5, 1_100, true));
        assertThat(p.calls).containsExactly(RouteProfile.PEDESTRIAN, RouteProfile.AUTO);
    }

    @Test
    void noMode_noWalkingRoute_taxi() {
        RoutingFakes.CountingProvider p = provider(prof -> prof == RouteProfile.PEDESTRIAN ? RouteResult.noRoute()
                : ok(200, 1_100));

        assertThat(job(p, null).leg(A, B).mode()).isEqualTo(TransportMode.TAXI_RIDE_HAILING);
    }

    @Test
    void missingCoordinates_unknown_noCall() {
        RoutingFakes.CountingProvider p = provider(prof -> ok(1, 1));

        assertThat(job(p, TransportMode.MOTORBIKE).leg(A, NO_COORD))
                .isEqualTo(new JobRoutes.Leg(TransportMode.MOTORBIKE, null, null, false));
        assertThat(job(p, null).leg(NO_COORD, B))
                .isEqualTo(new JobRoutes.Leg(TransportMode.TAXI_RIDE_HAILING, null, null, false));
        assertThat(p.calls).isEmpty();
    }

    @Test
    void samePlace_zero_noCall() {
        RoutingFakes.CountingProvider p = provider(prof -> ok(1, 1));

        assertThat(job(p, null).leg(A, A)).isEqualTo(new JobRoutes.Leg(TransportMode.WALKING, 0, 0, true));
        assertThat(job(p, TransportMode.MOTORBIKE).leg(A, A))
                .isEqualTo(new JobRoutes.Leg(TransportMode.MOTORBIKE, 0, 0, true));
        assertThat(p.calls).isEmpty();
    }

    @Test
    void noRoute_unknownUnavailable() {
        RoutingFakes.CountingProvider p = provider(prof -> RouteResult.noRoute());

        assertThat(job(p, TransportMode.MOTORBIKE).leg(A, B))
                .isEqualTo(new JobRoutes.Leg(TransportMode.MOTORBIKE, null, null, false));
    }

    @Test
    void providerDown_askedTwicePerPair_memoizedPerPair() {
        RoutingFakes.CountingProvider p = provider(prof -> null);
        JobRoutes job = job(p, TransportMode.MOTORBIKE);

        assertThat(job.leg(A, B).available()).isFalse();
        assertThat(job.leg(B, A).available()).isFalse();
        assertThat(job.leg(A, B).minutes()).isNull();
        assertThat(p.calls).hasSize(4);
        assertThat(job.calls()).isEqualTo(4);
    }

    @Test
    void sameJob_samePair_oneCall() {
        RoutingFakes.CountingProvider p = provider(prof -> ok(600, 2_000));
        JobRoutes job = job(p, TransportMode.MOTORBIKE);

        job.leg(A, B);
        job.leg(A, B);

        assertThat(p.calls).hasSize(1);
    }

    @Test
    void task031_tc07_estimatedWalkUnder1000m_walkingWithMinutes_noPolyline() {
        RoutingFakes.CountingProvider p = provider(prof -> prof == RouteProfile.PEDESTRIAN
                ? RouteResult.estimated(576, 800) : ok(200, 1_100));

        assertThat(job(p, null).leg(A, B)).isEqualTo(new JobRoutes.Leg(TransportMode.WALKING, 10, 800, false));
        assertThat(p.calls).containsExactly(RouteProfile.PEDESTRIAN);
    }

    @Test
    void task031_tc07_estimatedWalk1200m_taxi() {
        RoutingFakes.CountingProvider p = provider(prof -> prof == RouteProfile.PEDESTRIAN
                ? RouteResult.estimated(864, 1_200) : ok(200, 1_500));

        assertThat(job(p, null).leg(A, B)).isEqualTo(new JobRoutes.Leg(TransportMode.TAXI_RIDE_HAILING, 5, 1_500, true));
        assertThat(p.calls).containsExactly(RouteProfile.PEDESTRIAN, RouteProfile.AUTO);
    }

    @Test
    void task031_tc07_fixedWalking_estimated() {
        RoutingFakes.CountingProvider p = provider(prof -> RouteResult.estimated(1_440, 2_000));

        assertThat(job(p, TransportMode.WALKING).leg(A, B))
                .isEqualTo(new JobRoutes.Leg(TransportMode.WALKING, 24, 2_000, false));
    }

    @Test
    void task031_tc07_vehicleSourceDown_walkingStillEstimated_vehicleAskedTwicePerPair() {
        Place c = place(4, "21.0400", "105.8400");
        RoutingFakes.CountingProvider p = provider(prof -> prof == RouteProfile.PEDESTRIAN
                ? RouteResult.estimated(1_440, 2_000) : null);
        p.versionOf = prof -> prof == RouteProfile.PEDESTRIAN ? "estimate" : "vietmap-route-v4";
        JobRoutes job = job(p, null);

        assertThat(job.leg(A, B)).isEqualTo(new JobRoutes.Leg(TransportMode.TAXI_RIDE_HAILING, null, null, false));
        assertThat(job.leg(B, c).mode()).isEqualTo(TransportMode.TAXI_RIDE_HAILING);
        assertThat(job.leg(B, c).minutes()).isNull();

        assertThat(p.calls).containsExactly(RouteProfile.PEDESTRIAN, RouteProfile.AUTO, RouteProfile.AUTO,
                RouteProfile.PEDESTRIAN, RouteProfile.AUTO, RouteProfile.AUTO);
    }

    @Test
    void task032_tc01_availableLeg_keepsPolylineOfSameResult() {
        RoutingFakes.CountingProvider p = provider(prof -> prof == RouteProfile.PEDESTRIAN
                ? RouteResult.available(720, 999, "walkPoly") : RouteResult.available(200, 1_100, "carPoly"));
        JobRoutes job = job(p, null);

        assertThat(job.leg(A, B)).isEqualTo(new JobRoutes.Leg(TransportMode.WALKING, 12, 999, true));
        assertThat(job.polyline(A, B)).isEqualTo("walkPoly");
        assertThat(job(p, TransportMode.MOTORBIKE).polyline(A, B)).isEqualTo("carPoly");
    }

    @Test
    void task032_tc01_estimatedOrDownOrNoCoordinates_noPolyline() {
        RoutingFakes.CountingProvider estimated = provider(prof -> RouteResult.estimated(1_440, 800));
        assertThat(job(estimated, TransportMode.WALKING).polyline(A, B)).isNull();

        RoutingFakes.CountingProvider down = provider(prof -> null);
        assertThat(job(down, TransportMode.MOTORBIKE).polyline(A, B)).isNull();

        RoutingFakes.CountingProvider ok = provider(prof -> ok(600, 2_000));
        assertThat(job(ok, TransportMode.MOTORBIKE).polyline(A, NO_COORD)).isNull();
        assertThat(job(ok, TransportMode.MOTORBIKE).polyline(A, A)).isNull();
    }

    @Test
    void vehicleRequests_countOnlyRequestsSentForVehicles_notCacheHits() {
        RoutingFakes.CountingProvider p = provider(prof -> ok(600, 2_000));
        RouteService service = RoutingFakes.service(p);
        JobRoutes first = service.forJob(null); // đi bộ 2 km ⇒ hỏi thêm ô tô
        first.leg(A, B);
        JobRoutes second = service.forJob(null);
        second.leg(A, B);

        assertThat(first.calls()).isEqualTo(2);
        assertThat(first.vehicleRequests()).isEqualTo(1);
        assertThat(second.calls()).isEqualTo(2);
        assertThat(second.vehicleRequests()).isZero();
        assertThat(second.quotaReached()).isFalse();
    }

    @Test
    void quotaReached_notCountedAsRequest_failedRequestsAre() {
        JobRoutes quota = job(provider(prof -> {
            throw new RouteQuotaExceededException("limit");
        }), TransportMode.MOTORBIKE);
        quota.leg(A, B);
        JobRoutes down = job(provider(prof -> null), TransportMode.MOTORBIKE);
        down.leg(A, B);

        assertThat(quota.quotaReached()).isTrue();
        assertThat(quota.vehicleRequests()).isZero();
        assertThat(down.quotaReached()).isFalse();
        assertThat(down.vehicleRequests()).isEqualTo(2);
    }
}
