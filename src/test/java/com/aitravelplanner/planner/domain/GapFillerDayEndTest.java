package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.aitravelplanner.planner.domain.GapFillerTest.EVERY_DAY;
import static com.aitravelplanner.planner.domain.GapFillerTest.LEG_15;
import static com.aitravelplanner.planner.domain.GapFillerTest.NO_CAP;
import static com.aitravelplanner.planner.domain.GapFillerTest.at;
import static com.aitravelplanner.planner.domain.GapFillerTest.day;
import static com.aitravelplanner.planner.domain.GapFillerTest.pinned;
import static com.aitravelplanner.planner.domain.GapFillerTest.plan;
import static com.aitravelplanner.planner.domain.GapFillerTest.setOf;
import static com.aitravelplanner.planner.domain.GapFillerTest.t;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.BUFFER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.CREATED_EARLIER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.DA_NANG;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.MONDAY;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.frame;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.place;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.placeId;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.placeOpen;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.sequentialIds;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * TASK-104 §10 TC-01 → TC-09 — lấp khoảng trống cuối ngày (AC-BE-23.11). Khung giờ 08:00–21:00, mọi chặng 15 phút, địa
 * điểm dự phòng mở 08:00–21:00 nếu không nói khác.
 */
class GapFillerDayEndTest {

    static final UUID OTHER_DESTINATION = new UUID(9L, 9L);

    static SchedulablePlace open(int n, int minutes) {
        return openUntil(n, minutes, "21:00");
    }

    static SchedulablePlace openUntil(int n, int minutes, String closes) {
        return placeOpen(n, minutes, t("08:00"), t(closes), EVERY_DAY);
    }

    static GapFiller.Result fillEnds(TripFrame frame, ScheduledPlan plan, List<List<SchedulablePlace>> extras,
                                     Set<UUID> midDay, LegTimes legs, List<Set<UUID>> others) {
        Set<UUID> own = new HashSet<>();
        plan.days().forEach(d -> d.activities().forEach(a -> own.add(a.place().id())));
        return GapFiller.fillDayEnds(frame, plan, extras, NO_CAP, midDay, BUFFER, legs, legs, own, others,
                sequentialIds());
    }

    static GapFiller.Result fillEnds(LocalTime returnTime, ScheduledPlan plan, SchedulablePlace... extras) {
        return fillEnds(frame(1, null, returnTime, CREATED_EARLIER), plan, List.of(List.of(extras)), Set.of(), LEG_15,
                List.of());
    }

    static GapFiller.Result fillEnds(ScheduledPlan plan, SchedulablePlace... extras) {
        return fillEnds((LocalTime) null, plan, extras);
    }

    @Test
    void tc1_extraInsertedAfterLastActivity_othersKeepTime() {
        ScheduledPlan before = plan(at(1, "14:00", "15:00"));
        GapFiller.Result r = fillEnds(before, open(3, 60));

        assertThat(day(r)).containsExactly("1 14:00-15:00", "3 15:15-16:15");
        assertThat(r.inserted()).containsExactly(placeId(3));
        assertThat(r.plan().days().get(0).activities().get(0)).isEqualTo(before.days().get(0).activities().get(0));
    }

    @Test
    void tc2_endsBefore1700_filled_at1700_not() {
        assertThat(day(fillEnds(plan(at(1, "14:00", "16:59")), open(3, 60)))).endsWith("3 17:14-18:14");
        assertThat(fillEnds(plan(at(1, "14:00", "17:00")), open(3, 60)).inserted()).isEmpty();
    }

    @Test
    void tc3_returnTime_needs120MinutesLeft() {
        assertThat(fillEnds(t("18:00"), plan(at(1, "14:00", "16:01")), open(3, 60)).inserted()).isEmpty();
        assertThat(day(fillEnds(t("18:00"), plan(at(1, "14:00", "16:00")), open(3, 60)))).endsWith("3 16:15-17:15");
    }

    @Test
    void tc4_singleActivityDay_twoInserted_noThird() {
        GapFiller.Result r = fillEnds(plan(at(1, "08:00", "09:00")), open(3, 60), open(4, 60), open(5, 60));

        assertThat(day(r)).containsExactly("1 08:00-09:00", "3 09:15-10:15", "4 10:30-11:30");
    }

    @Test
    void tc5_oneAlreadyInsertedMidDay_onlyOneMore() {
        GapFiller.Result r = fillEnds(frame(1, null, null, CREATED_EARLIER),
                plan(at(1, "08:00", "09:00"), at(2, "09:15", "10:15"), at(6, "12:00", "13:00")),
                List.of(List.of(open(3, 60), open(4, 60))), setOf(2), LEG_15, List.of());

        assertThat(r.inserted()).containsExactly(placeId(3));
    }

    @Test
    void twoAlreadyInsertedMidDay_none() {
        GapFiller.Result r = fillEnds(frame(1, null, null, CREATED_EARLIER),
                plan(at(1, "08:00", "09:00"), at(2, "09:15", "10:15"), at(6, "14:00", "15:00")),
                List.of(List.of(open(3, 60))), setOf(2, 6), LEG_15, List.of());

        assertThat(r.inserted()).isEmpty();
    }

    @Test
    void tc6_wouldLoseLunch_notInserted() {
        assertThat(fillEnds(plan(at(1, "08:00", "11:00"), at(2, "11:00", "13:00")), open(3, 60)).inserted()).isEmpty();
    }

    @Test
    void tc7_wouldLoseDinner_nextInserted() {
        GapFiller.Result r = fillEnds(plan(at(1, "15:00", "16:30")), open(3, 200), open(4, 60));

        assertThat(day(r)).containsExactly("1 15:00-16:30", "4 16:45-17:45");
    }

    @Test
    void tc8_ownExtrasFirst_thenOtherDaysOfSameDestination() {
        ScheduledPlan plan = threeDays();
        SchedulablePlace own = open(3, 60);
        SchedulablePlace z = open(4, 60);
        SchedulablePlace w = open(5, 60);

        GapFiller.Result used = fillEnds(threeDayFrame(), plan,
                List.of(List.of(place(1, 60)), List.of(w), List.of(z)), Set.of(), LEG_15, List.of());
        GapFiller.Result both = fillEnds(threeDayFrame(), plan, List.of(List.of(own), List.of(w), List.of(z)),
                Set.of(), LEG_15, List.of());

        assertThat(day(used)).containsExactly("1 14:00-15:00", "4 15:15-16:15");
        assertThat(day(both)).containsExactly("1 14:00-15:00", "3 15:15-16:15", "4 16:30-17:30");
        assertThat(used.plan().days().subList(1, 3)).isEqualTo(plan.days().subList(1, 3));
    }

    @Test
    void tc9_closedOrUnknownDuration_skipped() {
        GapFiller.Result r = fillEnds(plan(at(1, "14:00", "15:00")), openUntil(3, 60, "15:30"), place(4, null),
                open(5, 60));

        assertThat(day(r)).containsExactly("1 14:00-15:00", "5 15:15-16:15");
    }

    @Test
    void unknownLeg_usesBuffer() {
        GapFiller.Result r = fillEnds(frame(1, null, null, CREATED_EARLIER), plan(at(1, "14:00", "15:00")),
                List.of(List.of(open(3, 60))), Set.of(), LegTimes.UNKNOWN, List.of());

        assertThat(day(r)).endsWith("3 " + t("15:00").plusMinutes(BUFFER) + "-" + t("16:00").plusMinutes(BUFFER));
    }

    @Test
    void overlappingRetainedActivities_countFromLatestEnding() {
        GapFiller.Result r = fillEnds(plan(pinned(1, "12:00", "16:00"), pinned(2, "13:00", "14:00")), open(3, 60));

        assertThat(day(r)).endsWith("3 16:15-17:15");
    }

    @Test
    void sharesOnlyHalfWithOtherOption_inserted() {
        // {1} và {2, 3}; chèn 3 ⇒ chung 1 trong 2 địa điểm, không quá nửa (TASK-139 FR-T139-3).
        GapFiller.Result r = fillEnds(frame(1, null, null, CREATED_EARLIER), plan(at(1, "14:00", "15:00")),
                List.of(List.of(open(3, 60))), Set.of(), LEG_15, List.of(setOf(2, 3)));

        assertThat(r.inserted()).containsExactly(placeId(3));
    }

    @Test
    void wouldReuseMoreThanHalf_notInserted() {
        // {1, 2} và {2, 3}; chèn 3 ⇒ chung cả 2 địa điểm của phương án kia.
        GapFiller.Result r = fillEnds(frame(1, null, null, CREATED_EARLIER),
                plan(at(2, "12:00", "13:00"), at(1, "14:00", "15:00")), List.of(List.of(open(3, 60))), Set.of(),
                LEG_15, List.of(setOf(2, 3)));

        assertThat(r.inserted()).isEmpty();
    }

    @Test
    void emptyDayOrNothingFits_samePlan() {
        ScheduledPlan empty = plan();
        ScheduledPlan noFit = plan(at(1, "14:00", "15:00"));

        assertThat(fillEnds(empty, open(3, 60)).plan()).isSameAs(empty);
        assertThat(fillEnds(noFit, open(3, 400)).plan()).isSameAs(noFit);
    }

    /** Ngày 1 và 3 ở Đà Nẵng, ngày 2 ở nơi khác; chỉ ngày 1 hết lịch sớm. */
    private static ScheduledPlan threeDays() {
        return new ScheduledPlan(List.of(
                new Day(MONDAY, 1, DA_NANG, List.of(at(1, "14:00", "15:00")), null),
                late(2, OTHER_DESTINATION), late(3, DA_NANG)), List.of(), List.of());
    }

    private static TripFrame threeDayFrame() {
        return new TripFrame(MONDAY, 3, List.of(DA_NANG, OTHER_DESTINATION), null, null, CREATED_EARLIER);
    }

    private static Day late(int dayIndex, UUID destination) {
        return new Day(MONDAY.plusDays(dayIndex - 1L), dayIndex, destination,
                List.of(new Activity(new UUID(1L, 20 + dayIndex), MONDAY.plusDays(dayIndex - 1L), t("18:00"),
                        t("19:00"), place(20 + dayIndex, 60))), null);
    }

    /** TASK-138 TC-11: ngày đã đủ trần của nhịp thì không chèn, kể cả khi hết lịch 13:00 (AC-BE-23.14). */
    @Test
    void task138_tc11_capReached_nothingInserted_capFour_twoInserted() {
        ScheduledPlan before = plan(at(1, "08:00", "08:30"), at(2, "12:30", "13:00"));

        assertThat(fillEndsWithCap(2, before, open(3, 60), open(4, 60)).inserted()).isEmpty();
        assertThat(fillEndsWithCap(3, before, open(3, 60), open(4, 60)).inserted()).containsExactly(placeId(3));
        assertThat(fillEndsWithCap(4, before, open(3, 60), open(4, 60)).inserted())
                .containsExactly(placeId(3), placeId(4));
    }

    static GapFiller.Result fillEndsWithCap(int cap, ScheduledPlan plan, SchedulablePlace... extras) {
        return GapFiller.fillDayEnds(frame(1, null, null, CREATED_EARLIER), plan, List.of(List.of(extras)),
                List.of(cap), Set.of(), BUFFER, LEG_15, LEG_15, setOf(1, 2), List.of(), sequentialIds());
    }
}
