package com.aitravelplanner.realtime.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.realtime.application.RealtimeTickets.Grant;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** TASK-202 TC-1 · {@code realtime-api.md} v0.1 §2.1. */
class RealtimeTicketsTest {

    static final class MovingClock extends Clock {

        private volatile Instant now = Instant.parse("2026-12-31T03:00:00Z");

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private final MovingClock clock = new MovingClock();
    private final RealtimeTickets tickets = new RealtimeTickets(clock);
    private final Grant grant = new Grant(UUID.randomUUID(), UUID.randomUUID(), "bearer-secret");

    @Test
    void ticket_redeemedOnce() {
        String ticket = tickets.issue(grant);
        assertThat(ticket).hasSizeGreaterThanOrEqualTo(43).matches("[A-Za-z0-9_-]+");
        assertThat(tickets.redeem(ticket)).contains(grant);
        assertThat(tickets.redeem(ticket)).isEmpty();
        assertThat(tickets.redeem(null)).isEmpty();
        assertThat(tickets.redeem("x")).isEmpty();
    }

    @Test
    void ticket_expiresAt30Seconds() {
        String early = tickets.issue(grant);
        String late = tickets.issue(grant);
        clock.advance(Duration.ofMillis(29_999));
        assertThat(tickets.redeem(early)).isPresent();
        clock.advance(Duration.ofMillis(1));
        assertThat(tickets.redeem(late)).isEmpty();
    }

    // AC-1
    @Test
    void ticket_redeemedConcurrently_oneWins() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            for (int round = 0; round < 20; round++) {
                // Sang phút khác để không chạm trần 20 vé.
                clock.advance(Duration.ofMinutes(1));
                String ticket = tickets.issue(grant);
                CyclicBarrier start = new CyclicBarrier(8);
                List<Future<Boolean>> running = new ArrayList<>();
                for (int i = 0; i < 8; i++) {
                    running.add(pool.submit(() -> {
                        start.await();
                        return tickets.redeem(ticket).isPresent();
                    }));
                }
                int won = 0;
                for (Future<Boolean> f : running) {
                    won += f.get() ? 1 : 0;
                }
                assertThat(won).isEqualTo(1);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void issue_limitedPerAccountPerMinute() {
        for (int i = 0; i < 20; i++) {
            tickets.issue(new Grant(grant.accountId(), UUID.randomUUID(), "t"));
        }
        clock.advance(Duration.ofSeconds(15));
        ApiException e = catchThrowableOfType(ApiException.class, () -> tickets.issue(grant));
        assertThat(e.code()).isEqualTo(ErrorCode.COMMON_RATE_LIMITED);
        assertThat(e.retryAfterSeconds()).isBetween(45L, 46L);
        assertThat(tickets.issue(new Grant(UUID.randomUUID(), UUID.randomUUID(), "t"))).isNotBlank();
        clock.advance(Duration.ofSeconds(45));
        assertThat(tickets.issue(grant)).isNotBlank();
    }

    @Test
    void purge_forgetsExpired() {
        tickets.issue(grant);
        tickets.purge();
        assertThat(tickets.size()).isEqualTo(2);
        clock.advance(Duration.ofMinutes(1));
        tickets.purge();
        assertThat(tickets.size()).isZero();
    }

    @Test
    void grant_toStringHidesToken() {
        assertThat(grant.toString()).doesNotContain("bearer-secret");
    }
}
