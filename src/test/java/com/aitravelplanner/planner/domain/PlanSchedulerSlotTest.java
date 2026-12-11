package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.DropReason;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.planner.domain.PlanSchedulerTest.BUFFER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.CREATED_EARLIER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.DA_NANG;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.day;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.frame;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.place;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.placeId;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.placeOpen;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.sequentialIds;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-039 §10 TC-1 → TC-5 — bộ xếp giờ áp mốc buổi làm cận dưới (FR-T039-2, FR-T039-3, FR-T039-4). */
class PlanSchedulerSlotTest {

    static final DayOfWeek[] EVERY_DAY = DayOfWeek.values();

    final PlanScheduler scheduler = new PlanScheduler();

    static DaySelection slotted(List<SchedulablePlace> places, List<DaySlot> slots, Map<UUID, Integer> legs) {
        return new DaySelection(DA_NANG, places, legs, null, slots);
    }

    ScheduledPlan schedule(TripFrame frame, DaySelection d) {
        return scheduler.schedule(frame, List.of(d), BUFFER, sequentialIds());
    }

    static Activity activityOf(ScheduledPlan plan, int n) {
        return plan.days().get(0).activities().stream().filter(a -> a.place().id().equals(placeId(n))).findFirst()
                .orElseThrow();
    }

    @Test
    void tc1_eveningPlace_startsNotBefore1700() {
        DaySelection d = slotted(List.of(place(1, 60), placeOpen(2, 60, LocalTime.of(0, 0), LocalTime.of(23, 59),
                EVERY_DAY)), List.of(DaySlot.MORNING, DaySlot.EVENING), Map.of());

        ScheduledPlan plan = schedule(frame(1, null, null, CREATED_EARLIER), d);

        assertThat(activityOf(plan, 1).startTime()).isEqualTo(LocalTime.of(8, 0));
        assertThat(activityOf(plan, 1).endTime()).isEqualTo(LocalTime.of(9, 0));
        assertThat(activityOf(plan, 2).startTime()).isEqualTo(LocalTime.of(17, 0));
        assertThat(activityOf(plan, 2).endTime()).isEqualTo(LocalTime.of(18, 0));
        assertThat(plan.dropped()).isEmpty();
    }

    @Test
    void tc2_emptyMorning_afternoonStartsAt1200() {
        DaySelection d = slotted(List.of(placeOpen(3, 90, LocalTime.of(8, 0), LocalTime.of(17, 0), EVERY_DAY)),
                List.of(DaySlot.AFTERNOON), Map.of());

        ScheduledPlan plan = schedule(frame(1, null, null, CREATED_EARLIER), d);

        assertThat(activityOf(plan, 3).startTime()).isEqualTo(LocalTime.of(12, 0));
        assertThat(activityOf(plan, 3).endTime()).isEqualTo(LocalTime.of(13, 30));
    }

    @Test
    void tc2_afternoonPlaceOpeningLater_startsAtOpening() {
        DaySelection d = slotted(List.of(placeOpen(3, 90, LocalTime.of(14, 0), LocalTime.of(18, 0), EVERY_DAY)),
                List.of(DaySlot.AFTERNOON), Map.of());

        ScheduledPlan plan = schedule(frame(1, null, null, CREATED_EARLIER), d);

        assertThat(activityOf(plan, 3).startTime()).isEqualTo(LocalTime.of(14, 0));
    }

    @Test
    void tc3_morningOverruns1200_afternoonAfterItPlusLeg() {
        DaySelection d = slotted(List.of(place(4, 240), place(5, 60)), List.of(DaySlot.MORNING, DaySlot.AFTERNOON),
                Map.of(placeId(5), 20));

        ScheduledPlan plan = schedule(frame(1, null, null, CREATED_EARLIER), d);

        assertThat(activityOf(plan, 4).startTime()).isEqualTo(LocalTime.of(8, 0));
        assertThat(activityOf(plan, 4).endTime()).isEqualTo(LocalTime.of(12, 0));
        assertThat(activityOf(plan, 5).startTime()).isEqualTo(LocalTime.of(12, 20));
        assertThat(activityOf(plan, 5).endTime()).isEqualTo(LocalTime.of(13, 20));
    }

    @Test
    void tc3_morningSpillsIntoAfternoon_stillScheduled() {
        DaySelection d = slotted(List.of(place(4, 240), place(5, 60), place(6, 60)),
                List.of(DaySlot.MORNING, DaySlot.MORNING, DaySlot.AFTERNOON), Map.of());

        ScheduledPlan plan = schedule(frame(1, null, null, CREATED_EARLIER), d);

        // Cận dưới: địa điểm buổi sáng thứ hai tràn sang 12:15, vẫn được xếp.
        assertThat(activityOf(plan, 5).startTime()).isEqualTo(LocalTime.of(12, 15));
        assertThat(activityOf(plan, 6).startTime()).isEqualTo(LocalTime.of(13, 30));
        assertThat(plan.dropped()).isEmpty();
    }

    @Test
    void tc4_dayEndsBefore1700_eveningPlaceDropped() {
        DaySelection d = slotted(List.of(place(1, 60), place(7, 60)), List.of(DaySlot.MORNING, DaySlot.EVENING),
                Map.of());

        ScheduledPlan plan = schedule(frame(1, null, LocalTime.of(16, 0), CREATED_EARLIER), d);

        assertThat(plan.days().get(0).activities()).extracting(a -> a.place().id()).containsExactly(placeId(1));
        assertThat(plan.dropped()).singleElement().satisfies(x -> {
            assertThat(x.place().id()).isEqualTo(placeId(7));
            assertThat(x.reason()).isEqualTo(DropReason.NO_FITTING_SLOT);
        });
    }

    @Test
    void tc5_withoutSlots_sameAsBefore() {
        DaySelection without = day(DA_NANG, place(1, 240), place(2, 240), place(3, 240), place(4, 60));
        DaySelection allMorning = slotted(without.places(),
                List.of(DaySlot.MORNING, DaySlot.MORNING, DaySlot.MORNING, DaySlot.MORNING), Map.of());

        ScheduledPlan old = schedule(frame(1, null, null, CREATED_EARLIER), without);

        // Giá trị của PlanSchedulerTest.noDepartureOrReturn_everyActivityInside0800To2100 (trước TASK-039).
        assertThat(old.days().get(0).activities()).extracting(Activity::startTime)
                .containsExactly(LocalTime.of(8, 0), LocalTime.of(12, 15), LocalTime.of(16, 30));
        assertThat(without.slots()).containsOnly(DaySlot.MORNING).hasSize(4);
        assertThat(schedule(frame(1, null, null, CREATED_EARLIER), allMorning)).isEqualTo(old);
    }

    @Test
    void slotBounds_areNoonAndFivePm() {
        assertThat(DaySlot.MORNING.earliestStart()).isNull();
        assertThat(DaySlot.AFTERNOON.earliestStart()).isEqualTo(LocalTime.of(12, 0));
        assertThat(DaySlot.EVENING.earliestStart()).isEqualTo(LocalTime.of(17, 0));
    }
}
