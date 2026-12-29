package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.DayAnchors.Anchor;
import com.aitravelplanner.planner.domain.DayAnchors.Kind;
import com.aitravelplanner.planner.domain.DaySelection.IntercityLeg;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.aitravelplanner.planner.domain.PlanSchedulerTest.BUFFER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.CREATED_EARLIER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.DA_NANG;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.HOI_AN;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.MONDAY;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.frame;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.place;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.placeId;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-161 §10 TC-16, TC-17, TC-23 — các quãng phải chừa của một ngày (§6.1). */
class DayAnchorsTest {

    /** Địa điểm số 90 trở lên là quán ăn. */
    private static final Set<UUID> RESTAURANTS = Set.of(placeId(90), placeId(91));

    private static Activity pinned(int n, String start, String end) {
        return new Activity(new UUID(1L, n), MONDAY, LocalTime.parse(start), LocalTime.parse(end), place(n, 60), true,
                false);
    }

    private static DayAnchors of(TripFrame frame, int dayIndex, LegTimes legs, Activity... kept) {
        List<Day> days = new ArrayList<>();
        for (int i = 1; i <= frame.calendarDays(); i++) {
            days.add(new Day(frame.dateOf(i), i, DA_NANG, i == dayIndex ? List.of(kept) : List.of(), null));
        }
        return DayAnchors.of(frame, new ScheduledPlan(days, List.of(), List.of()), dayIndex, RESTAURANTS::contains,
                BUFFER, legs);
    }

    private static DayAnchors oneDay(Activity... kept) {
        return of(frame(1, null, null, CREATED_EARLIER), 1, LegTimes.UNKNOWN, kept);
    }

    private static List<Kind> kinds(DayAnchors anchors) {
        return anchors.anchors().stream().map(Anchor::kind).toList();
    }

    private static Anchor anchor(DayAnchors anchors, Kind kind) {
        return anchors.anchors().stream().filter(a -> a.kind() == kind).findFirst().orElseThrow();
    }

    private static Anchor range(Kind kind, int minutes, String from, String to) {
        return new Anchor(kind, minutes, LocalTime.parse(from), LocalTime.parse(to));
    }

    @Test
    void fullDay_allRanges() {
        assertThat(oneDay().anchors()).containsExactly(range(Kind.BREAKFAST, 45, "08:00", "09:30"),
                range(Kind.LUNCH, 60, "11:00", "14:00"), range(Kind.CAFE, 45, "12:30", "17:30"),
                range(Kind.DINNER, 60, "17:00", "21:00"));
    }

    @Test
    void tc16_retainedRestaurantAtNoon_isLunch() {
        DayAnchors day = oneDay(pinned(90, "12:00", "13:00"));

        assertThat(kinds(day)).containsExactly(Kind.BREAKFAST, Kind.CAFE, Kind.DINNER);
        assertThat(day.lunchBlocked()).isFalse();
    }

    @Test
    void retainedRestaurantOutsideMealTimes_isNotAMeal() {
        assertThat(kinds(oneDay(pinned(90, "15:30", "16:00"), pinned(91, "09:00", "09:30"))))
                .contains(Kind.LUNCH, Kind.DINNER);
    }

    @Test
    void retainedRestaurantAtNight_isDinner() {
        assertThat(kinds(oneDay(pinned(90, "20:30", "21:30")))).contains(Kind.LUNCH).doesNotContain(Kind.DINNER);
    }

    @Test
    void retainedAtLunchTime_lunchMovedToWiderRange() {
        DayAnchors day = oneDay(pinned(1, "12:00", "14:00"));

        assertThat(anchor(day, Kind.LUNCH)).isEqualTo(range(Kind.LUNCH, 60, "10:30", "15:30"));
        assertThat(day.lunchBlocked()).isFalse();
    }

    @Test
    void retainedAtDinnerTime_dinnerMovedToWiderRange_notPastDayEnd() {
        assertThat(anchor(oneDay(pinned(1, "18:00", "20:00")), Kind.DINNER))
                .isEqualTo(range(Kind.DINNER, 60, "16:30", "21:00"));
    }

    @Test
    void tc17_noRoomEvenInWiderRange_mealNotReserved() {
        DayAnchors noLunch = oneDay(pinned(1, "10:00", "16:00"));
        assertThat(kinds(noLunch)).doesNotContain(Kind.LUNCH).contains(Kind.DINNER);
        assertThat(noLunch.lunchBlocked()).isTrue();

        DayAnchors noDinner = oneDay(pinned(1, "17:00", "20:00"));
        assertThat(kinds(noDinner)).contains(Kind.LUNCH).doesNotContain(Kind.DINNER);
        assertThat(noDinner.dinnerBlocked()).isTrue();
    }

    @Test
    void retainedTakesOtherAnchor_thatAnchorDropped() {
        assertThat(kinds(oneDay(pinned(1, "08:00", "09:30")))).doesNotContain(Kind.BREAKFAST)
                .contains(Kind.LUNCH, Kind.CAFE, Kind.DINNER);
    }

    @Test
    void gapBetweenTwoRetained_mustAlsoHoldTheDirectTrip() {
        Activity a = pinned(1, "08:00", "12:00");
        Activity b = pinned(2, "14:00", "17:00");

        assertThat(anchor(of(frame(1, null, null, CREATED_EARLIER), 1, (x, y) -> 60, a, b), Kind.LUNCH).from())
                .isEqualTo(LocalTime.of(11, 0));
        assertThat(of(frame(1, null, null, CREATED_EARLIER), 1, (x, y) -> 100, a, b).lunchBlocked()).isTrue();
    }

    /** Trả phòng 10:15–10:45, ăn trưa 11:00–12:00 rồi mới tới nơi thứ hai: đi 51 phút nằm trong các quãng nghỉ. */
    @Test
    void lunchAfterCheckOutBetweenDistantPlaces_isProtected() {
        TripFrame frame = frame(3, null, null, CREATED_EARLIER);
        LegTimes legs = (a, b) -> 51;
        DayAnchors anchors = of(frame, 3, legs);
        Day before = dayOf(visit(1, "09:00", "10:00"), visit(2, "12:30", "15:00"), visit(3, "16:45", "17:45"));
        Day after = dayOf(visit(1, "09:00", "10:00"), visit(4, "12:00", "14:30"), visit(3, "16:45", "17:45"));

        assertThat(anchors.misses(Kind.LUNCH, before, BUFFER, legs)).isFalse();
        assertThat(anchors.misses(Kind.LUNCH, after, BUFFER, legs)).isTrue();
        assertThat(anchors.keepsMeals(before, after, BUFFER, legs)).isFalse();
    }

    @Test
    void lunchBetweenPlacesTooFarApart_isMissed() {
        LegTimes legs = (a, b) -> 100;

        assertThat(of(frame(1, null, null, CREATED_EARLIER), 1, legs).misses(Kind.LUNCH,
                dayOf(visit(1, "08:00", "11:00"), visit(2, "13:30", "18:00")), BUFFER, legs)).isTrue();
    }

    private static Activity visit(int n, String start, String end) {
        return new Activity(new UUID(1L, n), MONDAY, LocalTime.parse(start), LocalTime.parse(end), place(n, 60));
    }

    private static Day dayOf(Activity... activities) {
        return new Day(MONDAY, 1, DA_NANG, List.of(activities), null);
    }

    @Test
    void tc23_checkInFirstDay_checkOutLastDay_noneOnOneDayTrip() {
        TripFrame two = frame(2, null, null, CREATED_EARLIER);

        assertThat(anchor(of(two, 1, LegTimes.UNKNOWN), Kind.CHECK_IN))
                .isEqualTo(range(Kind.CHECK_IN, 60, "14:00", "21:00"));
        assertThat(kinds(of(two, 1, LegTimes.UNKNOWN))).doesNotContain(Kind.CHECK_OUT);
        assertThat(anchor(of(two, 2, LegTimes.UNKNOWN), Kind.CHECK_OUT))
                .isEqualTo(range(Kind.CHECK_OUT, 30, "08:00", "12:00"));
        assertThat(kinds(of(two, 2, LegTimes.UNKNOWN))).doesNotContain(Kind.CHECK_IN);
        assertThat(kinds(oneDay())).doesNotContain(Kind.CHECK_IN, Kind.CHECK_OUT);
    }

    @Test
    void middleDaySameDestination_noCheckInOrOut() {
        assertThat(kinds(of(frame(3, null, null, CREATED_EARLIER), 2, LegTimes.UNKNOWN)))
                .doesNotContain(Kind.CHECK_IN, Kind.CHECK_OUT);
    }

    @Test
    void travelDay_startsAfterArrival_checkInOnly() {
        TripFrame frame = new TripFrame(MONDAY, 3, List.of(DA_NANG, HOI_AN), null, null, CREATED_EARLIER);
        IntercityLeg leg = new IntercityLeg(DA_NANG, HOI_AN, 120);
        ScheduledPlan plan = new ScheduledPlan(List.of(new Day(frame.dateOf(1), 1, DA_NANG, List.of(), null),
                new Day(frame.dateOf(2), 2, HOI_AN, List.of(), leg),
                new Day(frame.dateOf(3), 3, HOI_AN, List.of(), null)), List.of(), List.of());

        DayAnchors day = DayAnchors.of(frame, plan, 2, id -> false, BUFFER, LegTimes.UNKNOWN);

        assertThat(day.start()).isEqualTo(10 * 60);
        assertThat(kinds(day)).containsExactly(Kind.LUNCH, Kind.CAFE, Kind.CHECK_IN, Kind.DINNER);
    }

    @Test
    void returnAt1500_noDinnerNoCafe() {
        DayAnchors day = of(frame(2, null, LocalTime.of(15, 0), CREATED_EARLIER), 2, LegTimes.UNKNOWN);

        assertThat(kinds(day)).containsExactly(Kind.BREAKFAST, Kind.CHECK_OUT, Kind.LUNCH);
        assertThat(day.dinnerBlocked()).isFalse();
    }
}
