package com.aitravelplanner.routing.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteQuotaExceededException;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.place.domain.Place;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static com.aitravelplanner.routing.application.RoutingFakes.place;
import static org.assertj.core.api.Assertions.assertThat;

/** BUG-014: một lần nguồn tuyến lỗi không làm mất các chặng còn lại của job (FR-T030-9 sửa 29/12/2026). */
class JobRoutesFailureTest {

    static final TransportMode BIKE = TransportMode.MOTORBIKE;
    static final RouteResult OK = RouteResult.available(600, 2_000, "x");
    static final List<Place> P = IntStream.range(0, 8)
            .mapToObj(i -> place(100 + i, "21.0" + (10 + i), "105.8" + (10 + i))).toList();

    /** Lần hỏi thứ n (từ 1) lỗi khi có trong {@code failing}. */
    static RoutingFakes.CountingProvider failingAt(Integer... failing) {
        List<Integer> bad = List.of(failing);
        int[] n = {0};
        return new RoutingFakes.CountingProvider(p -> bad.contains(++n[0]) ? null : OK);
    }

    static boolean known(JobRoutes job, int from) {
        return job.leg(P.get(from), P.get(from + 1)).minutes() != null;
    }

    @Test
    void oneFailure_askedAgainOnce_legKnown() {
        RoutingFakes.CountingProvider p = failingAt(1);
        JobRoutes job = RoutingFakes.service(p).forJob(BIKE);

        assertThat(known(job, 0)).isTrue();
        assertThat(p.calls).hasSize(2);
        assertThat(job.vehicleRequests()).isEqualTo(2);
        assertThat(job.isFailed(P.get(0), P.get(1))).isFalse();
    }

    @Test
    void pairFailsTwice_onlyThatLegUnknown_othersStillAsked() {
        RoutingFakes.CountingProvider p = failingAt(1, 2);
        JobRoutes job = RoutingFakes.service(p).forJob(BIKE);

        assertThat(known(job, 0)).isFalse();
        assertThat(known(job, 1)).isTrue();
        assertThat(known(job, 2)).isTrue();
        assertThat(known(job, 0)).isFalse();
        assertThat(p.calls).hasSize(4);
        assertThat(job.isSourceDown()).isFalse();
        assertThat(job.isFailed(P.get(0), P.get(1))).isTrue();
        assertThat(job.isFailed(P.get(1), P.get(2))).isFalse();
    }

    @Test
    void successBetweenFailures_resetsTheCount() {
        RoutingFakes.CountingProvider p = failingAt(1, 2, 3, 4, 6, 7, 8, 9);
        JobRoutes job = RoutingFakes.service(p).forJob(BIKE);

        assertThat(IntStream.range(0, 6).mapToObj(i -> known(job, i)))
                .containsExactly(false, false, true, false, false, true);
        assertThat(job.isSourceDown()).isFalse();
    }

    @Test
    void threePairsInARowFail_stopsAsking_savedRoutesStillUsed() {
        RoutingFakes.MemoryCache cache = new RoutingFakes.MemoryCache();
        RoutingFakes.CountingProvider p = new RoutingFakes.CountingProvider(x -> OK);
        RouteService service = RoutingFakes.service(p, cache, RoutingFakes.CLOCK);
        service.route(P.get(5), P.get(6), RouteProfile.MOTOR_SCOOTER);
        service.route(P.get(1), P.get(2), RouteProfile.MOTOR_SCOOTER);
        p.calls.clear();
        p.answer = x -> null;
        JobRoutes job = service.forJob(BIKE);

        // Tuyến đã lưu (1→2) không phải câu trả lời của nguồn nên không làm đếm lại từ đầu.
        assertThat(IntStream.range(0, 7).mapToObj(i -> known(job, i)))
                .containsExactly(false, true, false, false, false, true, false);
        assertThat(p.calls).hasSize(6);
        assertThat(job.isSourceDown()).isTrue();
    }

    @Test
    void quotaReached_notAskedAgain_stopsAtOnce() {
        RoutingFakes.CountingProvider p = new RoutingFakes.CountingProvider(x -> {
            throw new RouteQuotaExceededException("limit");
        });
        JobRoutes job = RoutingFakes.service(p).forJob(BIKE);

        assertThat(known(job, 0)).isFalse();
        assertThat(known(job, 1)).isFalse();
        assertThat(p.calls).hasSize(1);
        assertThat(job.isSourceDown()).isTrue();
        assertThat(job.quotaReached()).isTrue();
    }

    @Test
    void slowFailures_stopOnceTenSecondsWaited() {
        TickingClock clock = new TickingClock();
        RoutingFakes.CountingProvider p = new RoutingFakes.CountingProvider(x -> {
            clock.now = clock.now.plusSeconds(7);
            return null;
        });
        JobRoutes job = RoutingFakes.service(p, new RoutingFakes.MemoryCache(), clock).forJob(BIKE);

        assertThat(known(job, 0)).isFalse();
        assertThat(known(job, 1)).isFalse();
        assertThat(p.calls).hasSize(2);
        assertThat(job.isSourceDown()).isTrue();
    }

    @Test
    void waitsBeforeAskingAgain() {
        List<Long> waits = new ArrayList<>();
        RouteService service = new RouteService(failingAt(1), new RoutingFakes.MemoryCache(), RoutingFakes.CLOCK,
                new java.math.BigDecimal("1.5"), waits::add);

        assertThat(known(service.forJob(BIKE), 0)).isTrue();
        assertThat(waits).containsExactly(JobRoutes.RETRY_DELAY_MILLIS);
    }

    static final class TickingClock extends Clock {
        Instant now = Instant.parse("2026-12-29T00:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
