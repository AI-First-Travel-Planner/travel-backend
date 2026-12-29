package com.aitravelplanner.planner.domain;

import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.domain.DaySelection.IntercityLeg;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.DropReason;
import com.aitravelplanner.planner.domain.ScheduledPlan.UnscheduledReason;
import com.aitravelplanner.planner.domain.SchedulablePlace.OpeningPeriod;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-009 · FR-T009-1 → FR-T009-3 · AC-BE-23.1 → 23.7. */
class PlanSchedulerTest {

    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final UUID HOI_AN = UUID.fromString("01900000-0000-7000-8000-000000000003");
    /** Thứ Hai. */
    static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);
    static final LocalDateTime CREATED_EARLIER = LocalDateTime.of(2026, 12, 1, 9, 0);
    static final int BUFFER = 15;

    final PlanScheduler scheduler = new PlanScheduler();

    static Supplier<UUID> sequentialIds() {
        int[] n = {0};
        return () -> new UUID(0x0190_0000_0000_7000L, 0x8000_0000_0000_0000L + (++n[0]));
    }

    static UUID placeId(int n) {
        return new UUID(0x0190_0000_0000_7000L, 0x8000_0000_000e_0000L + n);
    }

    static SchedulablePlace place(int n, Integer minutes) {
        return new SchedulablePlace(placeId(n), PlaceType.ATTRACTION, minutes, null, Set.of());
    }

    static SchedulablePlace placeOpen(int n, int minutes, LocalTime opens, LocalTime closes, DayOfWeek... days) {
        List<OpeningPeriod> periods = new ArrayList<>();
        for (DayOfWeek d : days) {
            periods.add(new OpeningPeriod(d, opens, closes));
        }
        return new SchedulablePlace(placeId(n), PlaceType.ATTRACTION, minutes, periods, Set.of());
    }

    static DaySelection day(UUID destination, SchedulablePlace... places) {
        return new DaySelection(destination, List.of(places), Map.of(), null);
    }

    static TripFrame frame(int days, LocalTime departure, LocalTime ret, LocalDateTime createdAt) {
        return new TripFrame(MONDAY, days, List.of(DA_NANG), departure, ret, createdAt);
    }

    ScheduledPlan schedule(TripFrame frame, DaySelection... days) {
        return scheduler.schedule(frame, List.of(days), BUFFER, sequentialIds());
    }

    @Test
    void noDepartureOrReturn_everyActivityInside0800To2100() {
        ScheduledPlan plan = schedule(frame(1, null, null, CREATED_EARLIER),
                day(DA_NANG, place(1, 240), place(2, 240), place(3, 240), place(4, 60)));

        List<Activity> acts = plan.days().get(0).activities();
        assertThat(acts).extracting(Activity::startTime)
                .containsExactly(LocalTime.of(8, 0), LocalTime.of(12, 15), LocalTime.of(16, 30));
        assertThat(acts).allSatisfy(a -> {
            assertThat(a.startTime()).isAfterOrEqualTo(LocalTime.of(8, 0));
            assertThat(a.endTime()).isBeforeOrEqualTo(LocalTime.of(21, 0));
        });
        // 20:30 + 15 phút đệm + 60 phút > 21:00 ⇒ không xếp, không ép vào lịch.
        assertThat(plan.dropped()).singleElement().satisfies(d -> {
            assertThat(d.place().id()).isEqualTo(placeId(4));
            assertThat(d.reason()).isEqualTo(DropReason.NO_FITTING_SLOT);
        });
        assertThat(plan.unscheduledSuggestions()).isEmpty();
    }

    @Test
    void departureStartsFirstDay_returnEndsLastDay() {
        ScheduledPlan plan = schedule(frame(2, LocalTime.of(13, 0), LocalTime.of(10, 0), CREATED_EARLIER),
                day(DA_NANG, place(1, 60)),
                day(DA_NANG, place(2, 90), place(3, 60)));

        assertThat(plan.days().get(0).activities().get(0).startTime()).isEqualTo(LocalTime.of(13, 0));
        assertThat(plan.days().get(1).activities()).singleElement().satisfies(a -> {
            assertThat(a.startTime()).isEqualTo(LocalTime.of(8, 0));
            assertThat(a.endTime()).isEqualTo(LocalTime.of(9, 30));
        });
        assertThat(plan.dropped()).extracting(d -> d.place().id()).containsExactly(placeId(3));
    }

    @Test
    void departureBefore0800_dayStillStartsAt0800() {
        ScheduledPlan plan = schedule(frame(1, LocalTime.of(6, 0), null, CREATED_EARLIER), day(DA_NANG, place(1, 60)));

        assertThat(plan.days().get(0).activities().get(0).startTime()).isEqualTo(LocalTime.of(8, 0));
    }

    @Test
    void startsToday_noDeparture_createdAt1007_firstDayStartsAt1030() {
        TripFrame f = frame(2, null, null, LocalDateTime.of(MONDAY, LocalTime.of(10, 7)));

        ScheduledPlan plan = schedule(f, day(DA_NANG, place(1, 60)), day(DA_NANG, place(2, 60)));

        assertThat(plan.days().get(0).activities().get(0).startTime()).isEqualTo(LocalTime.of(10, 30));
        assertThat(plan.days().get(1).activities().get(0).startTime()).isEqualTo(LocalTime.of(8, 0));
    }

    @Test
    void startsToday_createdAtExactHalfHour_notPushedFurther() {
        TripFrame f = frame(1, null, null, LocalDateTime.of(MONDAY, LocalTime.of(11, 30)));

        ScheduledPlan plan = schedule(f, day(DA_NANG, place(1, 60)));

        assertThat(plan.days().get(0).activities().get(0).startTime()).isEqualTo(LocalTime.of(11, 30));
    }

    @Test
    void startsToday_createdAt2015_firstDayHasNoTimedActivity_placesAreNoTimeSlotOfThatDate() {
        TripFrame f = frame(2, null, null, LocalDateTime.of(MONDAY, LocalTime.of(20, 15)));

        ScheduledPlan plan = schedule(f, day(DA_NANG, place(1, 60), place(2, null)), day(DA_NANG, place(3, 60)));

        assertThat(plan.days().get(0).activities()).isEmpty();
        assertThat(plan.unscheduledSuggestions()).hasSize(2);
        assertThat(plan.unscheduledSuggestions().get(0)).satisfies(u -> {
            assertThat(u.place().id()).isEqualTo(placeId(1));
            assertThat(u.reason()).isEqualTo(UnscheduledReason.NO_TIME_SLOT);
            assertThat(u.date()).isEqualTo(MONDAY);
        });
        // Thiếu thời lượng vẫn là visit_duration_unknown, date = null (itinerary-api §3.5).
        assertThat(plan.unscheduledSuggestions().get(1)).satisfies(u -> {
            assertThat(u.place().id()).isEqualTo(placeId(2));
            assertThat(u.reason()).isEqualTo(UnscheduledReason.VISIT_DURATION_UNKNOWN);
            assertThat(u.date()).isNull();
        });
        assertThat(plan.days().get(1).activities()).hasSize(1);
    }

    @Test
    void createdLateButWithDepartureTime_isNotNoTimeSlot() {
        TripFrame f = frame(2, LocalTime.of(20, 30), null, LocalDateTime.of(MONDAY, LocalTime.of(20, 15)));

        ScheduledPlan plan = schedule(f, day(DA_NANG, place(1, 120)), day(DA_NANG, place(2, 60)));

        assertThat(plan.unscheduledSuggestions()).isEmpty();
        assertThat(plan.dropped()).extracting(d -> d.reason()).containsExactly(DropReason.NO_FITTING_SLOT);
    }

    @Test
    void placeOpen0800To1700_onlyScheduledInsideOpeningHours() {
        SchedulablePlace museum = placeOpen(2, 60, LocalTime.of(8, 0), LocalTime.of(17, 0), DayOfWeek.values());
        SchedulablePlace afternoon = placeOpen(3, 60, LocalTime.of(14, 0), LocalTime.of(17, 0), DayOfWeek.values());

        ScheduledPlan plan = schedule(frame(1, null, null, CREATED_EARLIER),
                day(DA_NANG, place(1, 480), museum, afternoon));

        // 08:00–16:00, +15 đệm ⇒ 16:15–17:15 vượt giờ đóng ⇒ không xếp bảo tàng.
        assertThat(plan.dropped()).extracting(d -> d.place().id()).containsExactly(placeId(2), placeId(3));
        assertThat(plan.days().get(0).activities()).hasSize(1);
    }

    @Test
    void placeOpeningLaterInDay_waitsUntilOpening() {
        SchedulablePlace afternoon = placeOpen(1, 60, LocalTime.of(14, 0), LocalTime.of(17, 0), DayOfWeek.values());

        ScheduledPlan plan = schedule(frame(1, null, null, CREATED_EARLIER), day(DA_NANG, afternoon));

        assertThat(plan.days().get(0).activities().get(0).startTime()).isEqualTo(LocalTime.of(14, 0));
        assertThat(plan.days().get(0).activities().get(0).endTime()).isEqualTo(LocalTime.of(15, 0));
    }

    @Test
    void closedOnMonday_notScheduledOnMonday() {
        SchedulablePlace closedMonday = placeOpen(1, 60, LocalTime.of(8, 0), LocalTime.of(17, 0),
                DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
                DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);

        ScheduledPlan plan = schedule(frame(2, null, null, CREATED_EARLIER),
                day(DA_NANG, closedMonday, place(2, 60)), day(DA_NANG, closedMonday));

        assertThat(plan.days().get(0).activities()).extracting(a -> a.place().id()).containsExactly(placeId(2));
        assertThat(plan.dropped()).singleElement().satisfies(d -> {
            assertThat(d.date()).isEqualTo(MONDAY);
            assertThat(d.reason()).isEqualTo(DropReason.CLOSED_ON_DATE);
        });
        assertThat(plan.days().get(1).activities()).extracting(a -> a.place().id()).containsExactly(placeId(1));
    }

    @Test
    void closedDate_notScheduledThatDate_evenWhenOpeningHoursUnknown() {
        SchedulablePlace p = new SchedulablePlace(placeId(1), PlaceType.ATTRACTION, 60, null, Set.of(MONDAY));

        ScheduledPlan plan = schedule(frame(1, null, null, CREATED_EARLIER), day(DA_NANG, p));

        assertThat(plan.days().get(0).activities()).isEmpty();
        assertThat(plan.dropped()).extracting(d -> d.reason()).containsExactly(DropReason.CLOSED_ON_DATE);
    }

    @Test
    void visitDurationUnknown_goesToUnscheduled_noDefaultDuration() {
        ScheduledPlan plan = schedule(frame(1, null, null, CREATED_EARLIER), day(DA_NANG, place(1, null), place(2, 60)));

        assertThat(plan.days().get(0).activities()).extracting(a -> a.place().id()).containsExactly(placeId(2));
        assertThat(plan.days().get(0).activities().get(0).startTime()).isEqualTo(LocalTime.of(8, 0));
        assertThat(plan.unscheduledSuggestions()).singleElement().satisfies(u -> {
            assertThat(u.reason()).isEqualTo(UnscheduledReason.VISIT_DURATION_UNKNOWN);
            assertThat(u.date()).isNull();
        });
    }

    @Test
    void knownLegTimeIsUsed_unknownLegUsesBuffer() {
        DaySelection d = new DaySelection(DA_NANG, List.of(place(1, 60), place(2, 60), place(3, 60)),
                Map.of(placeId(2), 40), null);

        ScheduledPlan plan = schedule(frame(1, null, null, CREATED_EARLIER), d);

        assertThat(plan.days().get(0).activities()).extracting(Activity::startTime)
                .containsExactly(LocalTime.of(8, 0), LocalTime.of(9, 40), LocalTime.of(10, 55));
    }

    @Test
    void activitiesGetIdsFromSupplier_dateAndIndexFollowTripFrame() {
        ScheduledPlan plan = schedule(frame(2, null, null, CREATED_EARLIER),
                day(DA_NANG, place(1, 60)), day(DA_NANG, place(2, 60)));

        assertThat(plan.days()).extracting(ScheduledPlan.Day::date).containsExactly(MONDAY, MONDAY.plusDays(1));
        assertThat(plan.days()).extracting(ScheduledPlan.Day::dayIndex).containsExactly(1, 2);
        assertThat(plan.days().get(1).activities().get(0).id())
                .isEqualTo(new UUID(0x0190_0000_0000_7000L, 0x8000_0000_0000_0002L));
        assertThat(plan.days().get(1).activities().get(0).date()).isEqualTo(MONDAY.plusDays(1));
    }

    @Test
    void sameInput_sameOutput() {
        TripFrame f = frame(1, null, null, CREATED_EARLIER);
        DaySelection d = day(DA_NANG, place(1, 60), place(2, null), place(3, 90));

        assertThat(scheduler.schedule(f, List.of(d), BUFFER, sequentialIds()))
                .isEqualTo(scheduler.schedule(f, List.of(d), BUFFER, sequentialIds()));
    }

    // ---- FR-T009-3 · chia ngày cho chuyến nhiều điểm đến (AC-BE-23.6)

    @Test
    void twoDestinationsThreeDays_eachDestinationAtLeastOneDay_totalEqualsCalendarDays() {
        List<UUID> split = PlanScheduler.splitDays(List.of(DA_NANG, HOI_AN), 3);

        assertThat(split).containsExactly(DA_NANG, DA_NANG, HOI_AN);
    }

    @Test
    void splitDays_keepsTripOrder_spreadsRemainderFromFirstDestination() {
        UUID c = UUID.fromString("01900000-0000-7000-8000-000000000004");

        assertThat(PlanScheduler.splitDays(List.of(DA_NANG, HOI_AN, c), 3)).containsExactly(DA_NANG, HOI_AN, c);
        assertThat(PlanScheduler.splitDays(List.of(DA_NANG, HOI_AN, c), 7))
                .containsExactly(DA_NANG, DA_NANG, DA_NANG, HOI_AN, HOI_AN, c, c);
        assertThat(PlanScheduler.splitDays(List.of(DA_NANG), 4)).containsExactly(DA_NANG, DA_NANG, DA_NANG, DA_NANG);
    }

    @Test
    void splitDays_moreDestinationsThanDays_rejected() {
        assertThatThrownBy(() -> PlanScheduler.splitDays(List.of(DA_NANG, HOI_AN), 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---- Ngày di chuyển liên tỉnh suy ra từ chặng liên tỉnh (OQ-BE-06 quyết định tạm)

    @Test
    void intercityLeg_marksTravelDay_andActivitiesStartAfterArrival() {
        TripFrame f = new TripFrame(MONDAY, 2, List.of(DA_NANG, HOI_AN), null, null, CREATED_EARLIER);
        DaySelection travel = new DaySelection(HOI_AN, List.of(place(2, 60)), Map.of(),
                new IntercityLeg(DA_NANG, HOI_AN, 180));

        ScheduledPlan plan = schedule(f, day(DA_NANG, place(1, 60)), travel);

        assertThat(plan.days().get(0).isIntercityTravelDay()).isFalse();
        assertThat(plan.days().get(1).isIntercityTravelDay()).isTrue();
        assertThat(plan.days().get(1).activities().get(0).startTime()).isEqualTo(LocalTime.of(11, 0));
    }

    @Test
    void intercityLegUnknownDuration_usesBufferBeforeFirstActivity() {
        TripFrame f = new TripFrame(MONDAY, 2, List.of(DA_NANG, HOI_AN), null, null, CREATED_EARLIER);
        DaySelection travel = new DaySelection(HOI_AN, List.of(place(2, 60)), Map.of(),
                new IntercityLeg(DA_NANG, HOI_AN, null));

        ScheduledPlan plan = schedule(f, day(DA_NANG, place(1, 60)), travel);

        assertThat(plan.days().get(1).activities().get(0).startTime()).isEqualTo(LocalTime.of(8, 15));
    }

    // --- TASK-023 · FR-T023-2, FR-T023-3 · AC-T023-2, 5, 9 ---

    @Test
    void splitDaysRetaining_noRetained_sameAsEvenSplit() {
        assertThat(PlanScheduler.splitDaysRetaining(List.of(DA_NANG, HOI_AN), 5, Map.of()))
                .contains(PlanScheduler.splitDays(List.of(DA_NANG, HOI_AN), 5))
                .contains(List.of(DA_NANG, DA_NANG, DA_NANG, HOI_AN, HOI_AN));
    }

    @Test
    void splitDaysRetaining_newOrder_retainedDayKeepsItsDestination() {
        // Thứ tự mới [Hội An, Đà Nẵng], hoạt động giữ lại của Đà Nẵng ở ngày 2 ⇒ (1, 4).
        assertThat(PlanScheduler.splitDaysRetaining(List.of(HOI_AN, DA_NANG), 5, Map.of(2, DA_NANG)))
                .contains(List.of(HOI_AN, DA_NANG, DA_NANG, DA_NANG, DA_NANG));
    }

    @Test
    void splitDaysRetaining_noSplitSatisfiesRetained_empty() {
        // Đà Nẵng ở ngày 2 và Hội An ở ngày 4, thứ tự [Hội An, Đà Nẵng] ⇒ không chia liền khối được.
        assertThat(PlanScheduler.splitDaysRetaining(List.of(HOI_AN, DA_NANG), 5, Map.of(2, DA_NANG, 4, HOI_AN)))
                .isEmpty();
    }

    @Test
    void splitDaysRetaining_picksSplitClosestToEven() {
        // [Đà Nẵng, Hội An], Hội An ở ngày 3 ⇒ (2, 3), không phải (1, 4) hay chia đều (3, 2).
        assertThat(PlanScheduler.splitDaysRetaining(List.of(DA_NANG, HOI_AN), 5, Map.of(3, HOI_AN)))
                .contains(List.of(DA_NANG, DA_NANG, HOI_AN, HOI_AN, HOI_AN));
    }

    @Test
    void splitDaysRetaining_tieBreak_moreDaysForEarlierDestination() {
        // 3 điểm đến, 7 ngày, chia đều (3, 2, 2); ngày 4 buộc thuộc điểm đến 3 ⇒ (2, 1, 4) lệch 4, (1, 2, 4) lệch 4,
        // (3, 0, …) không hợp lệ; hoà ⇒ chọn (2, 1, 4).
        UUID third = UUID.fromString("01900000-0000-7000-8000-000000000004");
        assertThat(PlanScheduler.splitDaysRetaining(List.of(DA_NANG, HOI_AN, third), 7, Map.of(4, third)))
                .contains(List.of(DA_NANG, DA_NANG, HOI_AN, third, third, third, third));
    }

    static Activity retained(int n, LocalDate date, String start, String end, boolean pinned, boolean edited) {
        LocalTime s = LocalTime.parse(start);
        LocalTime e = LocalTime.parse(end);
        return new Activity(new UUID(0x0190_0000_0000_7000L, 0x8000_0000_00ff_0000L + n), date, s, e,
                place(100 + n, (int) java.time.Duration.between(s, e).toMinutes()), pinned, edited);
    }

    @Test
    void retainedActivity_aiPlacesFillGapsAroundIt() {
        Activity kept = retained(1, MONDAY, "10:00", "12:00", true, false);

        ScheduledPlan plan = scheduler.schedule(frame(1, null, null, CREATED_EARLIER),
                List.of(day(DA_NANG, place(1, 90), place(2, 90))), 30, sequentialIds(),
                Map.of(MONDAY, List.of(kept)));

        List<Activity> acts = plan.days().get(0).activities();
        assertThat(acts).hasSize(3);
        assertThat(acts.get(0).place().id()).isEqualTo(placeId(1));
        assertThat(acts.get(0).startTime()).isEqualTo(LocalTime.of(8, 0));
        assertThat(acts.get(0).endTime()).isEqualTo(LocalTime.of(9, 30));
        assertThat(acts.get(1)).isEqualTo(kept);
        assertThat(acts.get(2).place().id()).isEqualTo(placeId(2));
        assertThat(acts.get(2).startTime()).isEqualTo(LocalTime.of(12, 30));
        assertThat(acts.get(2).endTime()).isEqualTo(LocalTime.of(14, 0));
        assertThat(acts.get(0).pinned()).isFalse();
        assertThat(acts.get(0).manuallyEdited()).isFalse();
    }

    @Test
    void retainedActivity_gapTooSmall_aiPlaceDropped_retainedUnchanged() {
        // Khung 08:00–21:00; giữ lại 08:30–20:30 ⇒ không còn khoảng 60 phút + đệm 30 phút.
        Activity kept = retained(1, MONDAY, "08:30", "20:30", false, true);

        ScheduledPlan plan = scheduler.schedule(frame(1, null, null, CREATED_EARLIER),
                List.of(day(DA_NANG, place(1, 60))), 30, sequentialIds(), Map.of(MONDAY, List.of(kept)));

        assertThat(plan.days().get(0).activities()).containsExactly(kept);
        assertThat(plan.dropped()).extracting(ScheduledPlan.DroppedPlace::reason)
                .containsExactly(DropReason.NO_FITTING_SLOT);
    }

    @Test
    void retainedActivity_outsideWindowAndOnDayWithoutAiPlaces_keptAsIs() {
        Activity early = retained(1, MONDAY, "06:00", "07:00", true, false);
        Activity late = retained(2, MONDAY.plusDays(1), "21:30", "22:30", false, true);

        ScheduledPlan plan = scheduler.schedule(frame(2, null, null, CREATED_EARLIER),
                List.of(day(DA_NANG), day(DA_NANG)), BUFFER, sequentialIds(),
                Map.of(MONDAY, List.of(early), MONDAY.plusDays(1), List.of(late)));

        assertThat(plan.days().get(0).activities()).containsExactly(early);
        assertThat(plan.days().get(1).activities()).containsExactly(late);
    }

    @Test
    void task162_tc08_wideDay_firstPlaceStillStartsAt0800_nothingAfter2100() {
        ScheduledPlan plan = schedule(TripFrameTest.wide(1, null, null, CREATED_EARLIER),
                day(DA_NANG, place(1, 240), place(2, 240), place(3, 240), place(4, 60)));

        assertThat(plan.days().get(0).activities()).extracting(Activity::startTime)
                .containsExactly(LocalTime.of(8, 0), LocalTime.of(12, 15), LocalTime.of(16, 30));
        assertThat(plan.dropped()).extracting(d -> d.place().id()).containsExactly(placeId(4));
    }

    @Test
    void task162_ac1_wideDay_departureOfLongerTripIgnored_oneDayTripCut() {
        assertThat(schedule(TripFrameTest.wide(2, "13:00", null, CREATED_EARLIER), day(DA_NANG, place(1, 60)),
                day(DA_NANG, place(2, 60))))
                .isEqualTo(schedule(TripFrameTest.wide(2, null, null, CREATED_EARLIER), day(DA_NANG, place(1, 60)),
                        day(DA_NANG, place(2, 60))));
        assertThat(schedule(TripFrameTest.wide(1, "13:00", null, CREATED_EARLIER), day(DA_NANG, place(1, 60)))
                .days().get(0).activities().get(0).startTime()).isEqualTo(LocalTime.of(13, 0));
    }

    @Test
    void task162_tc19_wideDay_createdAt2115_placesOfFirstDayHaveNoTimeSlot() {
        ScheduledPlan plan = schedule(TripFrameTest.wide(2, "06:00", null, TripFrameTest.today("21:15")),
                day(DA_NANG, place(1, 60), place(2, 60)), day(DA_NANG, place(3, 60)));

        assertThat(plan.days().get(0).activities()).isEmpty();
        assertThat(plan.dropped()).isEmpty();
        assertThat(plan.unscheduledSuggestions()).hasSize(2).allSatisfy(u -> {
            assertThat(u.reason()).isEqualTo(UnscheduledReason.NO_TIME_SLOT);
            assertThat(u.date()).isEqualTo(MONDAY);
        });
        assertThat(plan.days().get(1).activities()).hasSize(1);
    }
}
