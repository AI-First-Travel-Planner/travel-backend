package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.DayOrderOptimizer.Point;
import com.aitravelplanner.planner.domain.PaceSelector.Assigned;
import com.aitravelplanner.planner.domain.PaceSelector.Candidate;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import static com.aitravelplanner.planner.domain.GapFillerTest.at;
import static com.aitravelplanner.planner.domain.GapFillerTest.pinned;
import static com.aitravelplanner.planner.domain.GapFillerTest.plan;
import static com.aitravelplanner.planner.domain.GapFillerTest.t;
import static com.aitravelplanner.planner.domain.OptionPace.BALANCED;
import static com.aitravelplanner.planner.domain.OptionPace.PACKED;
import static com.aitravelplanner.planner.domain.OptionPace.RELAXED;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.BUFFER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.CREATED_EARLIER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.DA_NANG;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.MONDAY;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.frame;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.place;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.placeId;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-138 §10 TC-04 → TC-10 — dự định nhịp, cắt nơi vượt trần, gắn nhịp theo số nơi thật (§6.2, §6.3). */
class PaceSelectorTest {

    static final UnaryOperator<Day> KEEP_TIMES = day -> day;

    static PaceSelector selector(TripFrame frame) {
        return selector(frame, id -> true, Map.of());
    }

    static PaceSelector selector(TripFrame frame, Predicate<UUID> matches, Map<UUID, Point> points) {
        return new PaceSelector(frame, BUFFER, matches, points::get);
    }

    static TripFrame days(int n) {
        return frame(n, null, null, CREATED_EARLIER);
    }

    /** Phương án có số nơi mỗi ngày là {@code counts}, mỗi nơi một giờ, id không trùng trong phương án. */
    static ScheduledPlan counts(int... counts) {
        List<Day> days = new ArrayList<>();
        int n = 0;
        for (int i = 0; i < counts.length; i++) {
            List<Activity> acts = new ArrayList<>();
            for (int k = 0; k < counts[i]; k++) {
                n++;
                LocalTime start = LocalTime.of(8 + 2 * k, 0);
                acts.add(new Activity(new UUID(1L, n), MONDAY.plusDays(i), start, start.plusHours(1), place(n, 60)));
            }
            days.add(new Day(MONDAY.plusDays(i), i + 1, DA_NANG, acts, null));
        }
        return new ScheduledPlan(days, List.of(), List.of());
    }

    /** Cả hai bước như pipeline khi không có gì để lấp: dự định, cắt, gắn nhịp. */
    static List<Assigned> select(TripFrame frame, ScheduledPlan... plans) {
        PaceSelector selector = selector(frame);
        List<OptionPace> intended = PaceSelector.intended(List.of(plans));
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < plans.length; i++) {
            candidates.add(new Candidate(i, intended.get(i), selector.trim(plans[i], intended.get(i), KEEP_TIMES),
                    KEEP_TIMES));
        }
        return selector.assign(candidates);
    }

    static List<String> summary(List<Assigned> assigned) {
        return assigned.stream().map(a -> a.index() + " " + a.pace().value() + " " + perDay(a.plan())).toList();
    }

    static List<Integer> perDay(ScheduledPlan plan) {
        return plan.days().stream().map(OptionPace::placesIn).toList();
    }

    static List<UUID> placesOf(ScheduledPlan plan) {
        return plan.days().get(0).activities().stream().map(a -> a.place().id()).toList();
    }

    static ScheduledPlan trimDay(OptionPace pace, Predicate<UUID> matches, Map<UUID, Point> points,
                                 Activity... activities) {
        return selector(days(1), matches, points).trim(plan(activities), pace, KEEP_TIMES);
    }

    @Test
    void tc04_totals8_6_4_threePaces() {
        assertThat(summary(select(days(2), counts(4, 4), counts(3, 3), counts(2, 2))))
                .containsExactly("0 packed [4, 4]", "1 balanced [3, 3]", "2 relaxed [2, 2]");
    }

    @Test
    void tc04_intendedByTotal_notByOrder_tieKeepsOrder() {
        assertThat(PaceSelector.intended(List.of(counts(2, 2), counts(4, 4), counts(3, 3))))
                .containsExactly(RELAXED, PACKED, BALANCED);
        assertThat(PaceSelector.intended(List.of(counts(3, 3), counts(4, 2), counts(4, 4))))
                .containsExactly(BALANCED, RELAXED, PACKED);
    }

    @Test
    void tc05_allFull_trimmedTo8_6_4() {
        assertThat(summary(select(days(2), counts(4, 4), counts(4, 4), counts(4, 4))))
                .containsExactly("0 packed [4, 4]", "1 balanced [3, 3]", "2 relaxed [2, 2]");
    }

    @Test
    void tc06_notEnoughForPacked_balancedAndRelaxed_thirdDropped() {
        assertThat(summary(select(days(2), counts(3, 3), counts(3, 3), counts(2, 2))))
                .containsExactly("0 balanced [3, 3]", "1 relaxed [2, 2]");
    }

    @Test
    void tc07_twoPlacesEach_oneRelaxed() {
        assertThat(summary(select(days(2), counts(1, 1), counts(1, 1), counts(1, 1))))
                .containsExactly("0 relaxed [1, 1]");
    }

    @Test
    void tc08_dayUnderTwoHours_samePaces_onlyRelaxed() {
        assertThat(summary(select(frame(1, t("08:00"), t("09:30"), CREATED_EARLIER), counts(1), counts(1), counts(1))))
                .containsExactly("0 relaxed [1]");
    }

    @Test
    void minimumCountsPlacesAfterTrimming() {
        // 4 + 1 = 5 đủ mức của balanced (5), nhưng cắt theo trần 3 còn 3 + 1 = 4 ⇒ không đạt.
        assertThat(summary(select(days(2), counts(4, 1)))).containsExactly("0 relaxed [2, 1]");
    }

    @Test
    void minimums_matchSpecTable() {
        // §6.3: 3 ngày thường, packed cần 11, balanced cần 8.
        assertThat(summary(select(days(3), counts(4, 4, 3)))).containsExactly("0 packed [4, 4, 3]");
        assertThat(summary(select(days(3), counts(4, 3, 3)))).containsExactly("0 balanced [3, 3, 3]");
        assertThat(summary(select(days(3), counts(3, 3, 2)))).containsExactly("0 balanced [3, 3, 2]");
        assertThat(summary(select(days(3), counts(3, 2, 2)))).containsExactly("0 relaxed [2, 2, 2]");
    }

    @Test
    void allDaysHaveFourRetained_onlyRelaxed_nothingCut() {
        ScheduledPlan four = plan(pinned(1, "08:00", "09:00"), pinned(2, "10:00", "11:00"),
                pinned(3, "12:00", "13:00"), pinned(4, "14:00", "15:00"));

        assertThat(summary(select(days(1), four, four))).containsExactly("0 relaxed [4]");
    }

    @Test
    void tc09_placeWithoutInterestCutFirst_evenIfAnotherIsFarAway() {
        Map<UUID, Point> points = Map.of(placeId(1), new Point(16.00, 108), placeId(2), new Point(16.01, 108),
                placeId(3), new Point(17.00, 109), placeId(4), new Point(16.02, 108));

        ScheduledPlan r = trimDay(BALANCED, id -> !id.equals(placeId(2)), points, at(1, "08:00", "09:00"),
                at(2, "10:00", "11:00"), at(3, "12:00", "13:00"), at(4, "14:00", "15:00"));

        assertThat(placesOf(r)).containsExactly(placeId(1), placeId(3), placeId(4));
        assertThat(r.unscheduledSuggestions()).isEmpty();
    }

    @Test
    void tc10_allMatch_placeSavingMostDistanceCut_missingCoordinatesSaveNothing() {
        Map<UUID, Point> points = Map.of(placeId(1), new Point(16.00, 108), placeId(3), new Point(17.00, 109),
                placeId(4), new Point(16.02, 108));

        assertThat(placesOf(trimDay(BALANCED, id -> true, points, at(1, "08:00", "09:00"), at(2, "10:00", "11:00"),
                at(3, "12:00", "13:00"), at(4, "14:00", "15:00"))))
                .containsExactly(placeId(1), placeId(2), placeId(4));
    }

    @Test
    void tc10_equalSaving_largerIdCut() {
        // 04 và 01 cùng cách hai nơi ở giữa một đoạn như nhau ⇒ bỏ 04 dù 04 đứng đầu ngày.
        Point far = new Point(16.10, 108);
        Point middle = new Point(16.00, 108);
        Map<UUID, Point> points = Map.of(placeId(4), far, placeId(2), middle, placeId(3), middle, placeId(1), far);

        assertThat(placesOf(trimDay(BALANCED, id -> true, points, at(4, "08:00", "09:00"), at(2, "10:00", "11:00"),
                at(3, "12:00", "13:00"), at(1, "14:00", "15:00"))))
                .containsExactly(placeId(2), placeId(3), placeId(1));
    }

    @Test
    void retainedNeverCut_evenWithoutInterest() {
        ScheduledPlan r = trimDay(RELAXED, id -> !Set.of(placeId(1), placeId(2)).contains(id), Map.of(),
                pinned(1, "08:00", "09:00"), pinned(2, "10:00", "11:00"), at(3, "12:00", "13:00"),
                at(4, "14:00", "15:00"));

        assertThat(placesOf(r)).containsExactly(placeId(1), placeId(2));
    }

    @Test
    void rescheduledDayUsed_unlessItLosesAPlace() {
        ScheduledPlan full = plan(at(1, "08:00", "09:00"), at(2, "10:00", "11:00"), at(3, "12:00", "13:00"));
        PaceSelector selector = selector(days(1));
        Day earlier = plan(at(1, "08:00", "09:00"), at(2, "09:15", "10:15")).days().get(0);
        Day shorter = plan(at(1, "08:00", "09:00")).days().get(0);

        assertThat(selector.trim(full, RELAXED, d -> earlier).days()).containsExactly(earlier);
        assertThat(selector.trim(full, RELAXED, d -> shorter).days().get(0).activities())
                .containsExactly(at(1, "08:00", "09:00"), at(2, "10:00", "11:00"));
    }

    @Test
    void dayWithinCap_untouched_notRescheduled() {
        ScheduledPlan two = counts(2, 2);

        assertThat(selector(days(2)).trim(two, RELAXED, d -> {
            throw new AssertionError("không được xếp lại ngày chưa vượt trần");
        })).isEqualTo(two);
    }
}
