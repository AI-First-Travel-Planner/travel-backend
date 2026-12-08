package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.planner.domain.PlanSchedulerTest.BUFFER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.CREATED_EARLIER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.DA_NANG;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.MONDAY;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.day;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.frame;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.place;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.placeId;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.sequentialIds;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-030 §10 TC-08, TC-09 — bộ xếp giờ dùng thời gian chặng (FR-T030-7). */
class PlanSchedulerLegTimesTest {

    final PlanScheduler scheduler = new PlanScheduler();

    static LegTimes legs(Map<List<UUID>, Integer> minutes) {
        return (from, to) -> minutes.get(List.of(from.id(), to.id()));
    }

    @Test
    void tc08_knownLeg_usedBetweenActivities_unknownUsesBuffer() {
        DaySelection d = day(DA_NANG, place(1, 60), place(2, 60), place(3, 60));

        ScheduledPlan plan = scheduler.schedule(frame(1, null, null, CREATED_EARLIER), List.of(d), BUFFER,
                sequentialIds(), Map.of(), legs(Map.of(List.of(placeId(1), placeId(2)), 40)));

        assertThat(plan.days().get(0).activities()).extracting(Activity::startTime)
                .containsExactly(LocalTime.of(8, 0), LocalTime.of(9, 40), LocalTime.of(10, 55));
    }

    @Test
    void tc08_zeroLeg_back2back() {
        DaySelection d = day(DA_NANG, place(1, 60), place(2, 60));

        ScheduledPlan plan = scheduler.schedule(frame(1, null, null, CREATED_EARLIER), List.of(d), BUFFER,
                sequentialIds(), Map.of(), legs(Map.of(List.of(placeId(1), placeId(2)), 0)));

        assertThat(plan.days().get(0).activities()).extracting(Activity::startTime)
                .containsExactly(LocalTime.of(8, 0), LocalTime.of(9, 0));
    }

    @Test
    void tc09_retainedNeighbour_needsLegBothWays() {
        Activity kept = new Activity(UUID.randomUUID(), MONDAY, LocalTime.of(9, 0), LocalTime.of(10, 0), place(9, 60),
                true, false);
        DaySelection d = day(DA_NANG, place(1, 45));
        Map<java.time.LocalDate, List<Activity>> retained = Map.of(MONDAY, List.of(kept));

        ScheduledPlan withLegs = scheduler.schedule(frame(1, null, null, CREATED_EARLIER), List.of(d), BUFFER,
                sequentialIds(), retained, legs(Map.of(List.of(placeId(1), placeId(9)), 30,
                        List.of(placeId(9), placeId(1)), 20)));
        ScheduledPlan buffered = scheduler.schedule(frame(1, null, null, CREATED_EARLIER), List.of(d), BUFFER,
                sequentialIds(), retained, LegTimes.UNKNOWN);

        assertThat(startOf(withLegs, placeId(1))).isEqualTo(LocalTime.of(10, 20));
        assertThat(startOf(buffered, placeId(1))).isEqualTo(LocalTime.of(8, 0));
    }

    static LocalTime startOf(ScheduledPlan plan, UUID placeId) {
        return plan.days().get(0).activities().stream().filter(a -> a.place().id().equals(placeId)).findFirst()
                .orElseThrow().startTime();
    }
}
