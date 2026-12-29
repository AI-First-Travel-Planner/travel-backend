package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.DayAnchors.Kind;
import com.aitravelplanner.planner.domain.DaySpreader.Outcome;
import com.aitravelplanner.planner.domain.DaySpreader.PlacedAnchor;
import com.aitravelplanner.planner.domain.DaySpreader.Result;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.planner.domain.DaySlot.AFTERNOON;
import static com.aitravelplanner.planner.domain.DaySlot.EVENING;
import static com.aitravelplanner.planner.domain.DaySlot.MORNING;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.BUFFER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.CREATED_EARLIER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.DA_NANG;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.frame;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.place;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.placeId;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.placeOpen;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-161 §10 TC-01 → TC-08, TC-13 → TC-15, TC-18, TC-21, TC-22. Mọi chặng 15 phút nếu không nói khác. */
class DaySpreaderTest {

    private static final LegTimes LEG_15 = (a, b) -> 15;
    private static final TripFrame ONE_DAY = frame(1, null, null, CREATED_EARLIER);

    /** Một nơi đang có trong lịch: giờ bắt đầu cũ và buổi. */
    private record Spot(SchedulablePlace place, String start, DaySlot slot) {
    }

    private static LocalTime t(String hhmm) {
        return LocalTime.parse(hhmm);
    }

    private static SchedulablePlace open(int n, int minutes, String opens, String closes) {
        return placeOpen(n, minutes, t(opens), t(closes), DayOfWeek.values());
    }

    private static SchedulablePlace allDay(int n, int minutes) {
        return open(n, minutes, "08:00", "21:00");
    }

    private static Activity pinned(int n, String start, String end) {
        return new Activity(new UUID(2L, n), ONE_DAY.dateOf(1), t(start), t(end), place(n, 60), true, false);
    }

    private static Result spread(TripFrame frame, int dayIndex, LegTimes estimate, LegTimes legs, List<Activity> kept,
                                 Spot... spots) {
        List<Activity> acts = new ArrayList<>(kept);
        Map<UUID, DaySlot> slots = new HashMap<>();
        for (Spot s : spots) {
            UUID id = new UUID(1L, s.place().id().getLeastSignificantBits());
            acts.add(new Activity(id, frame.dateOf(dayIndex), t(s.start()),
                    t(s.start()).plusMinutes(s.place().visitMinutes()), s.place()));
            slots.put(id, s.slot());
        }
        List<Day> days = new ArrayList<>();
        for (int i = 1; i <= frame.calendarDays(); i++) {
            days.add(new Day(frame.dateOf(i), i, DA_NANG, i == dayIndex ? acts : List.of(), null));
        }
        DayAnchors anchors = DayAnchors.of(frame, new ScheduledPlan(days, List.of(), List.of()), dayIndex, id -> false,
                BUFFER, estimate);
        return DaySpreader.spread(days.get(dayIndex - 1), anchors, slots, id -> false, BUFFER, estimate, legs);
    }

    private static Result spread(TripFrame frame, int dayIndex, Spot... spots) {
        return spread(frame, dayIndex, LEG_15, LEG_15, List.of(), spots);
    }

    private static Activity of(Result r, int n) {
        return r.day().activities().stream().filter(a -> a.place().id().equals(placeId(n))).findFirst().orElseThrow();
    }

    private static List<UUID> order(Result r) {
        return r.day().activities().stream().map(a -> a.place().id()).toList();
    }

    private static List<Kind> kinds(Result r) {
        return r.anchors().stream().map(PlacedAnchor::kind).toList();
    }

    /** Có {@code minutes} phút liền nhau không có hoạt động nào trong khoảng, chưa kể đi lại. */
    private static boolean isFree(Result r, String from, String to, int minutes) {
        LocalTime free = t(from);
        for (Activity a : r.day().activities()) {
            LocalTime end = a.startTime().isBefore(t(to)) ? a.startTime() : t(to);
            if (Duration.between(free, end).toMinutes() >= minutes) {
                return true;
            }
            free = a.endTime().isAfter(free) ? a.endTime() : free;
        }
        return Duration.between(free, t(to)).toMinutes() >= minutes;
    }

    private static void assertMealsFree(Result r) {
        assertThat(isFree(r, "11:00", "14:00", 60)).as("bữa trưa").isTrue();
        assertThat(isFree(r, "17:00", "21:00", 60)).as("bữa tối").isTrue();
        assertThat(kinds(r)).contains(Kind.LUNCH, Kind.DINNER);
    }

    @Test
    void tc01_relaxedTwoPlaces_oneInTheMorning_otherEndsFrom1700() {
        Result r = spread(ONE_DAY, 1, new Spot(allDay(1, 90), "08:00", MORNING),
                new Spot(allDay(2, 90), "12:00", AFTERNOON));

        assertThat(r.outcome()).isEqualTo(Outcome.SPREAD);
        assertThat(of(r, 1).startTime()).isBefore(t("11:00"));
        assertThat(of(r, 2).endTime()).isAfterOrEqualTo(t("17:00"));
        assertMealsFree(r);
    }

    /** AC-T161-4: mọi thời lượng tới 180 phút, ngày đầu, giữa, cuối chuyến và chuyến trong ngày. */
    @Test
    void ac4_everyDurationUpTo180() {
        for (int[] day : new int[][] {{1, 1}, {3, 1}, {3, 2}, {3, 3}}) {
            for (int a = 15; a <= 180; a += 15) {
                for (int b = 15; b <= 180; b += 15) {
                    Result r = spread(frame(day[0], null, null, CREATED_EARLIER), day[1],
                            new Spot(allDay(1, a), "08:00", MORNING), new Spot(allDay(2, b), "12:00", AFTERNOON));
                    String at = a + "/" + b + " ngày " + day[1] + "/" + day[0];
                    assertThat(of(r, 1).startTime()).as(at).isBefore(t("11:00"));
                    assertThat(of(r, 2).endTime()).as(at).isAfterOrEqualTo(t("17:00"));
                }
            }
        }
    }

    @Test
    void tc02_packedFourPlaces_allKept_mealsFree() {
        Result r = spread(ONE_DAY, 1, new Spot(allDay(1, 60), "08:00", MORNING),
                new Spot(allDay(2, 60), "09:15", MORNING), new Spot(allDay(3, 60), "12:00", AFTERNOON),
                new Spot(allDay(4, 60), "13:15", AFTERNOON));

        assertThat(order(r)).containsExactly(placeId(1), placeId(2), placeId(3), placeId(4));
        assertMealsFree(r);
        for (int i = 1; i < 4; i++) {
            assertThat(Duration.between(r.day().activities().get(i - 1).endTime(),
                    r.day().activities().get(i).startTime()).toMinutes()).isGreaterThanOrEqualTo(15);
        }
    }

    @Test
    void tc03_tooDense_oldTimesKept() {
        Spot[] spots = {new Spot(open(1, 90, "09:30", "21:00"), "09:30", MORNING),
                new Spot(open(2, 90, "09:30", "21:00"), "11:15", MORNING),
                new Spot(open(3, 150, "09:30", "21:00"), "13:00", AFTERNOON),
                new Spot(open(4, 90, "09:30", "21:00"), "15:45", AFTERNOON)};

        Result r = spread(frame(2, null, t("18:00"), CREATED_EARLIER), 2, spots);

        assertThat(r.outcome()).isEqualTo(Outcome.KEPT);
        assertThat(r.anchors()).isEmpty();
        assertThat(r.day().activities()).extracting(Activity::startTime)
                .containsExactly(t("09:30"), t("11:15"), t("13:00"), t("15:45"));
    }

    @Test
    void tc04_lastPlaceClosesAt1100_movedForward() {
        Result r = spread(ONE_DAY, 1, new Spot(allDay(1, 60), "08:00", MORNING),
                new Spot(allDay(2, 60), "09:00", MORNING), new Spot(open(3, 60, "08:00", "11:00"), "10:00", MORNING));

        assertThat(r.outcome()).isEqualTo(Outcome.REORDERED);
        assertThat(order(r)).containsExactlyInAnyOrder(placeId(1), placeId(2), placeId(3));
        assertThat(order(r).get(2)).isNotEqualTo(placeId(3));
        assertThat(of(r, 3).endTime()).isBeforeOrEqualTo(t("11:00"));
        assertMealsFree(r);
    }

    @Test
    void tc05_unknownOpeningHours_endsBy1800() {
        Result r = spread(ONE_DAY, 1, new Spot(allDay(1, 60), "08:00", MORNING),
                new Spot(place(2, 120), "12:00", AFTERNOON));

        assertThat(r.outcome()).isEqualTo(Outcome.SPREAD);
        assertThat(of(r, 2).endTime()).isBeforeOrEqualTo(t("18:00"));
    }

    @Test
    void tc06_returnAt1500_noDinner_everythingDoneBefore() {
        Result r = spread(frame(2, null, t("15:00"), CREATED_EARLIER), 2, new Spot(allDay(1, 60), "08:00", MORNING),
                new Spot(allDay(2, 60), "12:00", AFTERNOON));

        assertThat(r.outcome()).isEqualTo(Outcome.SPREAD);
        assertThat(kinds(r)).contains(Kind.LUNCH).doesNotContain(Kind.DINNER);
        assertThat(r.day().activities()).allSatisfy(a -> assertThat(a.endTime()).isBeforeOrEqualTo(t("15:00")));
    }

    @Test
    void tc07_retainedAtNoon_timeUnchanged_lunchMoved() {
        Activity kept = pinned(9, "12:00", "14:00");

        Result r = spread(ONE_DAY, 1, LEG_15, LEG_15, List.of(kept), new Spot(allDay(1, 60), "08:00", MORNING),
                new Spot(allDay(2, 60), "14:15", AFTERNOON));

        assertThat(r.outcome()).isEqualTo(Outcome.SPREAD);
        assertThat(r.day().activities()).contains(kept).hasSize(3);
        assertThat(kinds(r)).contains(Kind.LUNCH, Kind.DINNER);
        assertThat(isFree(r, "10:30", "15:30", 60)).isTrue();
    }

    @Test
    void tc08_noRoomForCafe_cafeDropped_restKept() {
        Result r = spread(ONE_DAY, 1, new Spot(allDay(1, 180), "08:00", MORNING),
                new Spot(allDay(2, 165), "12:00", AFTERNOON), new Spot(allDay(3, 165), "15:00", AFTERNOON));

        assertThat(kinds(r)).containsExactly(Kind.BREAKFAST, Kind.LUNCH, Kind.DINNER);
        assertMealsFree(r);
    }

    @Test
    void tc18_noRoomForBreakfast_breakfastDropped_allPlacesKept() {
        Result r = spread(ONE_DAY, 1, new Spot(allDay(1, 195), "08:00", MORNING),
                new Spot(allDay(2, 180), "12:00", AFTERNOON), new Spot(allDay(3, 180), "15:15", AFTERNOON));

        assertThat(kinds(r)).containsExactly(Kind.LUNCH, Kind.DINNER);
        assertThat(r.day().activities()).hasSize(3);
        assertMealsFree(r);
    }

    @Test
    void tc13_slotIsLowerBound() {
        Result evening = spread(ONE_DAY, 1, new Spot(allDay(1, 60), "19:30", EVENING));
        Result afternoon = spread(ONE_DAY, 1, new Spot(allDay(1, 60), "12:00", AFTERNOON));

        assertThat(evening.outcome()).isEqualTo(Outcome.SPREAD);
        assertThat(of(evening, 1).startTime()).isAfterOrEqualTo(t("17:00"));
        assertThat(afternoon.outcome()).isEqualTo(Outcome.SPREAD);
        assertThat(of(afternoon, 1).startTime()).isAfterOrEqualTo(t("12:00"));
    }

    @Test
    void tc14_reordered_eveningPlaceStaysInTheEvening() {
        Result r = spread(ONE_DAY, 1, new Spot(allDay(1, 60), "08:00", MORNING),
                new Spot(allDay(2, 60), "17:00", EVENING), new Spot(open(3, 60, "08:00", "11:00"), "18:15", MORNING));

        assertThat(r.outcome()).isEqualTo(Outcome.REORDERED);
        assertThat(of(r, 2).startTime()).isAfterOrEqualTo(t("17:00"));
        assertThat(of(r, 3).endTime()).isBeforeOrEqualTo(t("11:00"));
    }

    @Test
    void tc15_eveningPlaceUnknownHours_notLaterThanBefore() {
        Result r = spread(ONE_DAY, 1, new Spot(place(1, 90), "17:00", EVENING));

        assertThat(r.outcome()).isEqualTo(Outcome.SPREAD);
        assertThat(of(r, 1).startTime()).isEqualTo(t("17:00"));
        assertThat(of(r, 1).endTime()).isEqualTo(t("18:30"));
    }

    @Test
    void tc21_lunchBetweenDistantPlaces_directTripStillFits() {
        LegTimes far = (a, b) -> 100;

        Result r = spread(ONE_DAY, 1, far, far, List.of(), new Spot(open(1, 60, "08:00", "11:00"), "08:00", MORNING),
                new Spot(open(2, 60, "14:00", "21:00"), "14:00", AFTERNOON));

        assertThat(kinds(r)).contains(Kind.LUNCH);
        assertThat(Duration.between(of(r, 1).endTime(), of(r, 2).startTime()).toMinutes())
                .isGreaterThanOrEqualTo(160);
    }

    @Test
    void tc22_currentOrderFits_notChangedForLowerPenalty() {
        LegTimes longIfKept = (a, b) -> b.id().equals(placeId(2)) && a.id().equals(placeId(1))
                || b.id().equals(placeId(3)) && a.id().equals(placeId(2)) ? 60 : 5;

        Result r = spread(ONE_DAY, 1, longIfKept, longIfKept, List.of(), new Spot(allDay(1, 60), "08:00", MORNING),
                new Spot(allDay(2, 60), "10:00", MORNING), new Spot(allDay(3, 60), "12:00", MORNING));

        assertThat(r.outcome()).isEqualTo(Outcome.SPREAD);
        assertThat(order(r)).containsExactly(placeId(1), placeId(2), placeId(3));
    }

    /** Hoạt động giữ lại 12:00–17:15; theo ước lượng thì đi nơi 1 trước vẫn vừa, theo tuyến thật thì chỉ vừa khi đi sau. */
    @Test
    void retainedInDay_currentOrderOnlyFitsByEstimate_otherOrderStillTried() {
        Activity kept = pinned(9, "12:00", "17:15");

        Result r = spread(ONE_DAY, 1, (a, b) -> 20, (a, b) -> 45, List.of(kept),
                new Spot(open(1, 90, "09:00", "21:00"), "09:00", MORNING));

        assertThat(r.outcome()).isEqualTo(Outcome.REORDERED);
        assertThat(order(r)).containsExactly(placeId(9), placeId(1));
        assertThat(kinds(r)).contains(Kind.LUNCH, Kind.DINNER);
    }

    @Test
    void ac10_newOrderDoesNotFitRealRoutes_dayUnchanged() {
        Result r = spread(ONE_DAY, 1, LEG_15, (a, b) -> 600, List.of(), new Spot(allDay(1, 60), "08:00", MORNING),
                new Spot(allDay(2, 60), "09:00", MORNING), new Spot(open(3, 60, "08:00", "11:00"), "10:00", MORNING));

        assertThat(r.outcome()).isEqualTo(Outcome.KEPT);
        assertThat(r.day().activities()).extracting(Activity::startTime)
                .containsExactly(t("08:00"), t("09:00"), t("10:00"));
    }

    @Test
    void retainedOnly_dayUnchanged() {
        Result r = spread(ONE_DAY, 1, LEG_15, LEG_15, List.of(pinned(9, "10:00", "11:00")));

        assertThat(r.outcome()).isEqualTo(Outcome.NOTHING_TO_SPREAD);
        assertThat(r.day().activities()).hasSize(1);
    }

    /** Ngày có hoạt động giữ lại 17:00–19:00 nên bữa tối ở 19:15–20:15, còn nơi 1 dài 90 phút mở 19:00–23:00. */
    private static Result fullEvening(OptionPace pace, boolean evening, SchedulablePlace place) {
        TripFrame frame = TripFrameTest.wide(1, null, null, CREATED_EARLIER);
        Activity a = new Activity(new UUID(1L, 1), frame.dateOf(1), t("19:15"), t("20:45"), place);
        Day day = new Day(frame.dateOf(1), 1, DA_NANG, List.of(pinned(9, "17:00", "19:00"), a), null);
        DayAnchors anchors = DayAnchors.of(frame, new ScheduledPlan(List.of(day), List.of(), List.of()), 1, id -> false,
                BUFFER, LEG_15);
        return DaySpreader.spread(day, anchors, Map.of(a.id(), EVENING), id -> evening, pace, BUFFER, LEG_15, LEG_15);
    }

    @Test
    void task162_tc11_eveningPlace_packedUntil2200_relaxedUntil2100() {
        SchedulablePlace show = open(1, 90, "19:00", "23:00");

        for (OptionPace pace : List.of(OptionPace.PACKED, OptionPace.BALANCED)) {
            Result r = fullEvening(pace, true, show);
            assertThat(r.outcome()).isEqualTo(Outcome.SPREAD);
            assertThat(of(r, 1).startTime()).isEqualTo(t("20:30"));
            assertThat(of(r, 1).endTime()).isEqualTo(t("22:00"));
            assertThat(kinds(r)).contains(Kind.DINNER);
        }
        assertThat(of(fullEvening(OptionPace.RELAXED, true, show), 1).endTime()).isBeforeOrEqualTo(t("21:00"));
    }

    @Test
    void task162_ac4_ac13_otherPlaceOrUnknownHours_notAfter2100() {
        assertThat(of(fullEvening(OptionPace.PACKED, false, open(1, 90, "19:00", "23:00")), 1).endTime())
                .isBeforeOrEqualTo(t("21:00"));
        assertThat(of(fullEvening(OptionPace.PACKED, true, place(1, 90)), 1).endTime())
                .isBeforeOrEqualTo(t("21:00"));
    }

    @Test
    void task162_ac8_wideDay_breakfastFrom0700_placeNotBefore0800() {
        Result r = spread(TripFrameTest.wide(1, null, null, CREATED_EARLIER), 1,
                new Spot(open(1, 60, "06:00", "09:00"), "08:00", MORNING), new Spot(allDay(2, 60), "12:00", AFTERNOON));

        assertThat(r.outcome()).isEqualTo(Outcome.SPREAD);
        assertThat(of(r, 1).startTime()).isEqualTo(t("08:00"));
        assertThat(r.anchors()).filteredOn(a -> a.kind() == Kind.BREAKFAST).singleElement()
                .satisfies(a -> assertThat(a.start()).isEqualTo(t("07:00")));
        assertMealsFree(r);
    }

    /** Chặng liên tỉnh vẫn tính từ 08:00 như bộ xếp giờ, nên không nơi nào sớm hơn giờ tới. */
    @Test
    void task162_wideDay_intercityLegStillCountedFrom0800() {
        TripFrame frame = TripFrameTest.wide(2, null, null, CREATED_EARLIER);
        Activity a = new Activity(new UUID(1L, 1), frame.dateOf(2), t("11:00"), t("12:00"), allDay(1, 60));
        Day travel = new Day(frame.dateOf(2), 2, DA_NANG, List.of(a),
                new DaySelection.IntercityLeg(PlanSchedulerTest.HOI_AN, DA_NANG, 180));
        ScheduledPlan plan = new ScheduledPlan(List.of(new Day(frame.dateOf(1), 1, DA_NANG, List.of(), null), travel),
                List.of(), List.of());

        assertThat(DayAnchors.of(frame, plan, 2, id -> false, BUFFER, LEG_15).start()).isEqualTo(11 * 60);
    }
}
