package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.DaySelection.IntercityLeg;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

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

/** TASK-042 §10 TC-1 → TC-8c — lấp khoảng trống giữa ngày (FR-T042-2 → FR-T042-5). Mọi chặng 15 phút nếu không nói khác. */
class GapFillerTest {

    static final DayOfWeek[] EVERY_DAY = DayOfWeek.values();
    static final LegTimes LEG_15 = (a, b) -> 15;
    /** Không giới hạn số nơi mỗi ngày. */
    static final List<Integer> NO_CAP = Collections.nCopies(31, Integer.MAX_VALUE);

    static LocalTime t(String hhmm) {
        return LocalTime.parse(hhmm);
    }

    static SchedulablePlace open(int n, int minutes) {
        return placeOpen(n, minutes, t("08:00"), t("17:00"), EVERY_DAY);
    }

    static Activity at(int n, String start, String end) {
        return new Activity(new UUID(1L, n), MONDAY, t(start), t(end), place(n, 60));
    }

    static Activity pinned(int n, String start, String end) {
        return new Activity(new UUID(1L, n), MONDAY, t(start), t(end), place(n, 60), true, false);
    }

    static ScheduledPlan plan(IntercityLeg leg, Activity... activities) {
        return new ScheduledPlan(List.of(new Day(MONDAY, 1, DA_NANG, List.of(activities), leg)), List.of(), List.of());
    }

    static ScheduledPlan plan(Activity... activities) {
        return plan(null, activities);
    }

    static GapFiller.Result fill(TripFrame frame, ScheduledPlan plan, LegTimes estimate, LegTimes legs,
                                 List<Set<UUID>> others, SchedulablePlace... extras) {
        Set<UUID> own = new HashSet<>();
        plan.days().forEach(d -> d.activities().forEach(a -> own.add(a.place().id())));
        return GapFiller.fill(frame, plan, List.of(List.of(extras)), NO_CAP, BUFFER, estimate, legs, own, others,
                sequentialIds());
    }

    static GapFiller.Result fill(ScheduledPlan plan, SchedulablePlace... extras) {
        return fill(frame(1, null, null, CREATED_EARLIER), plan, LEG_15, LEG_15, List.of(), extras);
    }

    /** Lịch ngày 1 dạng {@code n start-end}. */
    static List<String> day(GapFiller.Result r) {
        return r.plan().days().get(0).activities().stream()
                .map(a -> (a.place().id().getLeastSignificantBits() - placeId(0).getLeastSignificantBits()) + " "
                        + a.startTime() + "-" + a.endTime()).toList();
    }

    static Set<UUID> setOf(int... n) {
        return new HashSet<>(Arrays.stream(n).mapToObj(PlanSchedulerTest::placeId).toList());
    }

    @Test
    void tc1_extraFitsGap_insertedEarliest_othersKeepTime() {
        ScheduledPlan before = plan(at(1, "08:00", "09:00"), at(2, "12:00", "13:00"));

        GapFiller.Result r = fill(before, open(3, 60));

        assertThat(day(r)).containsExactly("1 08:00-09:00", "3 09:15-10:15", "2 12:00-13:00");
        assertThat(r.inserted()).containsExactly(placeId(3));
        assertThat(r.plan().days().get(0).activities()).containsAll(before.days().get(0).activities());
        assertThat(r.plan().days().get(0).activities().get(1).isRetained()).isFalse();
    }

    @Test
    void tc2_gap119Minutes_unchanged() {
        ScheduledPlan before = plan(at(1, "08:00", "09:00"), at(2, "11:14", "12:14"));

        GapFiller.Result r = fill(before, open(3, 60));

        assertThat(r.plan()).isEqualTo(before);
        assertThat(r.inserted()).isEmpty();
    }

    @Test
    void tc3_gapExactly120Minutes_inserted() {
        assertThat(day(fill(plan(at(1, "08:00", "09:00"), at(2, "11:15", "12:15")), open(3, 60))))
                .containsExactly("1 08:00-09:00", "3 09:15-10:15", "2 11:15-12:15");
    }

    @Test
    void tc4_tooLong_unchanged() {
        ScheduledPlan before = plan(at(1, "08:00", "09:00"), at(2, "12:00", "13:00"));

        assertThat(fill(before, open(3, 180)).plan()).isEqualTo(before);
    }

    @Test
    void tc5_opensLater_startsAtOpening() {
        assertThat(day(fill(plan(at(1, "08:00", "09:00"), at(2, "12:00", "13:00")),
                placeOpen(3, 60, t("10:30"), t("17:00"), EVERY_DAY))))
                .containsExactly("1 08:00-09:00", "3 10:30-11:30", "2 12:00-13:00");
    }

    @Test
    void tc6_unknownDurationClosedOrAlreadyUsed_skipped_nextInserted() {
        GapFiller.Result r = fill(plan(at(1, "08:00", "09:00"), at(2, "12:00", "13:00")), place(3, null),
                placeOpen(4, 60, t("08:00"), t("17:00"), DayOfWeek.SUNDAY), open(1, 60), open(5, 60));

        assertThat(r.inserted()).containsExactly(placeId(5));
    }

    @Test
    void closedDate_skipped() {
        SchedulablePlace closed = new SchedulablePlace(placeId(3), open(3, 60).type(), 60,
                open(3, 60).openingPeriods(), Set.of(MONDAY));

        assertThat(fill(plan(at(1, "08:00", "09:00"), at(2, "12:00", "13:00")), closed).inserted()).isEmpty();
    }

    /** Chưa biết giờ mở cửa khác đóng cửa: xếp như bộ xếp giờ, bộ kiểm gắn cảnh báo. */
    @Test
    void unknownOpeningHours_inserted() {
        assertThat(fill(plan(at(1, "08:00", "09:00"), at(2, "12:00", "13:00")), place(3, 60)).inserted())
                .containsExactly(placeId(3));
    }

    @Test
    void tc7_threeGaps_twoInserted() {
        GapFiller.Result r = fill(plan(at(1, "08:00", "08:30"), at(2, "11:00", "11:30"), at(3, "14:30", "15:00"),
                at(4, "18:00", "19:00")), place(5, 60), place(6, 30), place(7, 60));

        assertThat(r.inserted()).hasSize(2);
        assertThat(r.plan().days().get(0).activities()).hasSize(6);
        assertThat(day(r)).contains("1 08:00-08:30", "2 11:00-11:30", "3 14:30-15:00", "4 18:00-19:00");
    }

    @Test
    void samePlaceNeverInsertedTwice() {
        GapFiller.Result r = fill(plan(at(1, "08:00", "08:30"), at(2, "11:00", "11:30"), at(3, "15:00", "15:30")),
                place(5, 60));

        assertThat(r.inserted()).containsExactly(placeId(5));
    }

    @Test
    void tc8_pinnedNeighbour_keepsTimeAndFlag() {
        Activity kept = pinned(2, "12:00", "13:00");

        GapFiller.Result r = fill(plan(at(1, "08:00", "09:00"), kept), open(3, 60));

        assertThat(r.inserted()).containsExactly(placeId(3));
        assertThat(r.plan().days().get(0).activities()).contains(kept);
    }

    @Test
    void retainedOutsideWindow_insertedStaysInsideWindow() {
        // Giờ đi 11:00: hoạt động giữ lúc 07:00 nằm ngoài khung giờ, địa điểm chèn không được bắt đầu trước 11:00.
        GapFiller.Result r = fill(frame(1, t("11:00"), null, CREATED_EARLIER),
                plan(pinned(1, "07:00", "08:00"), at(2, "15:00", "16:00")), LEG_15, LEG_15, List.of(), open(3, 60));

        assertThat(day(r)).containsExactly("1 07:00-08:00", "3 11:00-12:00", "2 15:00-16:00");
    }

    @Test
    void intercityDay_insertedAfterArrival() {
        IntercityLeg leg = new IntercityLeg(UUID.randomUUID(), DA_NANG, 120);

        GapFiller.Result r = fill(plan(leg, pinned(1, "07:00", "08:00"), at(2, "14:00", "15:00")), open(3, 60));

        assertThat(day(r)).contains("3 10:00-11:00");
    }

    @Test
    void overlappingRetained_gapCountedFromLatestEnd() {
        // 1 (08:00–11:30) trùm lên 2 (09:00–09:30): chỗ trống thật chỉ từ 11:30.
        ScheduledPlan before = plan(pinned(1, "08:00", "11:30"), pinned(2, "09:00", "09:30"),
                at(3, "13:00", "14:00"));

        assertThat(fill(before, place(4, 30)).plan()).isEqualTo(before);
    }

    @Test
    void tc8b_wouldTakeLastLunchHour_skipped_nextInserted() {
        GapFiller.Result r = fill(plan(at(1, "09:00", "10:00"), at(2, "13:30", "14:30")), open(3, 150), open(4, 60));

        assertThat(day(r)).containsExactly("1 09:00-10:00", "4 10:15-11:15", "2 13:30-14:30");
    }

    @Test
    void tc8c_exactly60MinutesLeft_inserted() {
        assertThat(day(fill(plan(at(1, "09:00", "10:00"), at(2, "13:30", "14:30")), open(3, 120))))
                .containsExactly("1 09:00-10:00", "3 10:15-12:15", "2 13:30-14:30");
    }

    /** TASK-080 TC-07: chèn làm mất giờ ăn tối (60 phút trong 17:00–21:00) ⇒ không chèn, thử địa điểm kế tiếp. */
    @Test
    void task080_tc07_wouldTakeDinnerHour_skipped_nextInserted() {
        GapFiller.Result r = fill(plan(at(1, "14:00", "15:00"), at(2, "19:30", "20:30")),
                placeOpen(3, 240, t("08:00"), t("22:00"), EVERY_DAY), placeOpen(4, 60, t("08:00"), t("22:00"),
                        EVERY_DAY));

        assertThat(day(r)).containsExactly("1 14:00-15:00", "4 15:15-16:15", "2 19:30-20:30");
    }

    @Test
    void task080_noDinnerHourBefore_ruleNotApplied() {
        // 17:00–21:00 đã kín từ trước ⇒ vẫn lấp khoảng trống buổi sáng.
        GapFiller.Result r = fill(plan(at(1, "08:00", "09:00"), at(2, "12:00", "21:00")), open(3, 60));

        assertThat(r.inserted()).containsExactly(placeId(3));
    }

    @Test
    void noLunchHourBefore_ruleNotApplied() {
        // 11:00–14:00 đã kín từ trước ⇒ vẫn lấp khoảng trống buổi chiều.
        GapFiller.Result r = fill(plan(at(1, "11:00", "14:00"), at(2, "17:00", "18:00")), place(3, 60));

        assertThat(r.inserted()).containsExactly(placeId(3));
    }

    @Test
    void ac6_wouldMakePairTooSimilar_skipped() {
        // {1, 2} và {2, 3, 4}; chèn 3 ⇒ chung 2 trong 3 địa điểm, quá nửa (TASK-139 FR-T139-3).
        ScheduledPlan before = plan(at(1, "08:00", "09:00"), at(2, "12:00", "13:00"));
        TripFrame frame = frame(1, null, null, CREATED_EARLIER);

        assertThat(fill(frame, before, LEG_15, LEG_15, List.of(setOf(2, 3, 4)), open(3, 60)).plan())
                .isEqualTo(before);
        assertThat(fill(frame, before, LEG_15, LEG_15, List.of(setOf(2, 3, 4)), open(3, 60), open(5, 60)).inserted())
                .containsExactly(placeId(5));
        // {1, 2} và {3, 4, 5}; chèn 3 ⇒ chung 1 trong 3, được chèn.
        assertThat(fill(frame, before, LEG_15, LEG_15, List.of(setOf(3, 4, 5)), open(3, 60)).inserted())
                .containsExactly(placeId(3));
        // Không đủ địa điểm để làm khác ⇒ nơi gọi không truyền phương án khác, được dùng lại (FR-T139-6).
        assertThat(fill(frame, before, LEG_15, LEG_15, List.of(), open(3, 60)).inserted())
                .containsExactly(placeId(3));
    }

    @Test
    void tc12_realLegLonger_nextTried_realLegsNotAskedWhenEstimateFails() {
        List<UUID> asked = new ArrayList<>();
        LegTimes real = (a, b) -> {
            asked.add(a.id());
            asked.add(b.id());
            return a.id().equals(placeId(4)) || b.id().equals(placeId(4)) ? 70 : 15;
        };

        GapFiller.Result r = fill(frame(1, null, null, CREATED_EARLIER),
                plan(at(1, "08:00", "09:00"), at(2, "12:00", "13:00")), LEG_15, real, List.of(), open(3, 170),
                open(4, 60), open(5, 60));

        assertThat(r.inserted()).containsExactly(placeId(5));
        assertThat(asked).contains(placeId(4)).doesNotContain(placeId(3));
    }

    @Test
    void unknownLeg_buffer15Minutes() {
        assertThat(day(fill(frame(1, null, null, CREATED_EARLIER),
                plan(at(1, "08:00", "09:00"), at(2, "12:00", "13:00")), LegTimes.UNKNOWN, LegTimes.UNKNOWN, List.of(),
                open(3, 60)))).contains("3 09:15-10:15");
    }

    @Test
    void zeroOrOneActivity_orNoExtra_unchanged() {
        ScheduledPlan one = plan(at(1, "08:00", "09:00"));
        ScheduledPlan empty = plan();
        ScheduledPlan two = plan(at(1, "08:00", "09:00"), at(2, "12:00", "13:00"));

        assertThat(fill(one, open(3, 60)).plan()).isEqualTo(one);
        assertThat(fill(empty, open(3, 60)).plan()).isEqualTo(empty);
        assertThat(fill(two).plan()).isEqualTo(two);
    }

    /** TASK-138 TC-11: ngày đã đủ trần của nhịp thì không chèn, kể cả khi trống 4 giờ (AC-BE-23.14). */
    @Test
    void task138_tc11_capReached_nothingInserted_capFour_twoInserted() {
        ScheduledPlan before = plan(at(1, "08:00", "08:30"), at(2, "12:30", "13:00"));

        assertThat(fillWithCap(2, before, open(3, 60), open(4, 60)).inserted()).isEmpty();
        assertThat(fillWithCap(3, before, open(3, 60), open(4, 60)).inserted()).containsExactly(placeId(3));
        assertThat(fillWithCap(4, before, open(3, 60), open(4, 60)).inserted())
                .containsExactly(placeId(3), placeId(4));
    }

    static GapFiller.Result fillWithCap(int cap, ScheduledPlan plan, SchedulablePlace... extras) {
        return GapFiller.fill(frame(1, null, null, CREATED_EARLIER), plan, List.of(List.of(extras)), List.of(cap),
                BUFFER, LEG_15, LEG_15, setOf(1, 2), List.of(), sequentialIds());
    }

    // ---------- thay tại chỗ (TASK-144 TC-08) ----------

    private static List<String> replaced(ScheduledPlan plan, int old, Predicate<Day> accept,
                                         SchedulablePlace... pool) {
        Day day = plan.days().get(0);
        Activity target = day.activities().stream().filter(a -> a.place().id().equals(placeId(old))).findFirst()
                .orElseThrow();
        return GapFiller.replace(frame(1, null, null, CREATED_EARLIER), day, target, List.of(pool), accept, BUFFER,
                        LEG_15, LEG_15)
                .map(d -> day(new GapFiller.Result(new ScheduledPlan(List.of(d), List.of(), List.of()), List.of())))
                .orElse(null);
    }

    private static final ScheduledPlan THREE = plan(at(1, "08:00", "09:00"), at(2, "10:00", "11:00"),
            at(3, "15:00", "16:00"));

    @Test
    void replace_firstMiddleLast_othersKeepTime() {
        assertThat(replaced(THREE, 1, d -> true, open(9, 60)))
                .containsExactly("9 08:00-09:00", "2 10:00-11:00", "3 15:00-16:00");
        assertThat(replaced(THREE, 2, d -> true, open(9, 60)))
                .containsExactly("1 08:00-09:00", "9 10:00-11:00", "3 15:00-16:00");
        assertThat(replaced(THREE, 3, d -> true, open(9, 60)))
                .containsExactly("1 08:00-09:00", "2 10:00-11:00", "9 15:00-16:00");
    }

    @Test
    void replace_unknownDurationClosedOrTooLong_skipped() {
        assertThat(replaced(THREE, 1, d -> true, place(7, null),
                placeOpen(8, 60, t("08:00"), t("17:00"), DayOfWeek.SUNDAY), open(6, 106), open(9, 105)))
                .containsExactly("9 08:00-09:45", "2 10:00-11:00", "3 15:00-16:00");
        assertThat(replaced(THREE, 1, d -> true, open(6, 106))).isNull();
    }

    @Test
    void replace_notFittingFromOldTime_startsEarlier() {
        // Đóng cửa 17:00: 130 phút từ 15:00 không kịp, sớm nhất là 14:15.
        ScheduledPlan afternoon = plan(at(1, "08:00", "09:00"), at(2, "13:00", "14:00"), at(3, "15:00", "16:00"));

        assertThat(replaced(afternoon, 3, d -> true, open(9, 130)))
                .containsExactly("1 08:00-09:00", "2 13:00-14:00", "9 14:15-16:25");
    }

    @Test
    void replace_losingLunchBreak_skipped() {
        ScheduledPlan lunch = plan(at(1, "09:00", "10:00"), at(2, "10:30", "11:30"), at(3, "13:00", "14:00"));

        // 110 phút sớm nhất từ 10:15 tới 12:05, tới nơi kế 12:20: chỉ còn 40 phút trống.
        assertThat(replaced(lunch, 2, d -> true, open(8, 110), open(9, 60)))
                .containsExactly("1 09:00-10:00", "9 10:30-11:30", "3 13:00-14:00");
    }

    @Test
    void replace_rejectedByCaller_nextTried() {
        assertThat(replaced(THREE, 1, d -> d.activities().stream().noneMatch(a -> a.place().id().equals(placeId(8))),
                open(8, 60), open(9, 60))).first().isEqualTo("9 08:00-09:00");
    }

    /** TASK-162 TC-18: ngày hết sớm, nơi dự phòng chỉ vừa sau 21:00 hoặc trước 08:00 thì không chèn, không thay vào. */
    @Test
    void task162_tc18_wideDay_onlyFitsOutsideVisitHours_notUsed() {
        TripFrame wide = TripFrameTest.wide(1, null, null, CREATED_EARLIER);
        ScheduledPlan early = plan(at(1, "09:00", "10:00"));
        SchedulablePlace night = placeOpen(3, 60, t("21:00"), t("23:00"), EVERY_DAY);
        SchedulablePlace dawn = placeOpen(4, 60, t("06:00"), t("08:30"), EVERY_DAY);

        assertThat(fill(wide, plan(at(1, "08:00", "09:00"), at(2, "20:00", "21:00")), LEG_15, LEG_15, List.of(),
                night, dawn).inserted()).isEmpty();
        assertThat(GapFiller.fillDayEnds(wide, early, List.of(List.of(night)), NO_CAP, Set.of(), BUFFER, LEG_15,
                LEG_15, setOf(1), List.of(), sequentialIds()).inserted()).isEmpty();
        assertThat(GapFiller.replace(wide, early.days().get(0), early.days().get(0).activities().get(0),
                List.of(night, dawn), d -> true, BUFFER, LEG_15, LEG_15)).isEmpty();
    }
}
