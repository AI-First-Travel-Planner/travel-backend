package com.aitravelplanner.planner.application;

import com.aitravelplanner.planner.domain.PlanJob;
import com.aitravelplanner.planner.persistence.PlanJobEntity;
import com.aitravelplanner.planner.persistence.PlanJobRepository;
import com.aitravelplanner.planner.persistence.PlanOptionRepository;
import com.aitravelplanner.trip.application.TripPlanningPort;
import com.aitravelplanner.trip.domain.PlanningSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * {@code planner} implement cổng {@link TripPlanningPort} của {@code trip} (TASK-012). Chạy trong giao dịch của người
 * gọi ({@code TripService}) — huỷ job và bỏ phương án cùng giao dịch với việc sửa chuyến đi.
 */
@Component
public class TripPlanningAdapter implements TripPlanningPort {

    private static final Logger log = LoggerFactory.getLogger(TripPlanningAdapter.class);

    private final PlanJobRepository jobs;
    private final PlanOptionRepository options;
    private final Clock clock;

    public TripPlanningAdapter(PlanJobRepository jobs, PlanOptionRepository options, Clock clock) {
        this.jobs = jobs;
        this.options = options;
        this.clock = clock;
    }

    @Override
    public Optional<PlanningSummary> planningOf(UUID tripId) {
        return Optional.ofNullable(planningOfAll(java.util.List.of(tripId)).get(tripId));
    }

    @Override
    public Map<UUID, PlanningSummary> planningOfAll(Collection<UUID> tripIds) {
        Map<UUID, PlanningSummary> out = new LinkedHashMap<>();
        if (tripIds.isEmpty()) {
            return out;
        }
        // Mới nhất trước ⇒ giữ dòng đầu tiên của mỗi chuyến đi.
        for (PlanJobEntity e : jobs.findOpenByTripIds(tripIds)) {
            PlanJob job = e.toDomain();
            out.putIfAbsent(job.tripId(), new PlanningSummary(job.id(), job.status().value(),
                    job.status() == PlanJob.Status.SUCCEEDED));
        }
        return out;
    }

    @Override
    public void cancelActive(UUID tripId) {
        int cancelled = jobs.cancelActive(tripId, clock.instant().truncatedTo(ChronoUnit.MICROS));
        int discarded = options.deleteByTripId(tripId);
        if (cancelled > 0 || discarded > 0) {
            log.info("trip changed tripId={} cancelledJobs={} discardedOptions={}", tripId, cancelled, discarded);
        }
    }
}
