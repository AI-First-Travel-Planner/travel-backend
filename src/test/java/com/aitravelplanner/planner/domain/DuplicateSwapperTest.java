package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.DayOrderOptimizer.Point;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.aitravelplanner.planner.domain.GapFillerTest.LEG_15;
import static com.aitravelplanner.planner.domain.GapFillerTest.at;
import static com.aitravelplanner.planner.domain.GapFillerTest.open;
import static com.aitravelplanner.planner.domain.GapFillerTest.pinned;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.BUFFER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.CREATED_EARLIER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.DA_NANG;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.MONDAY;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.frame;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.placeId;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-144 §10 TC-01 → TC-07. Mọi chặng 15 phút, mọi nơi cùng toạ độ và khớp sở thích nếu không nói khác. */
class DuplicateSwapperTest {

    private static final TripFrame FRAME = frame(2, null, null, CREATED_EARLIER);

    private final Map<UUID, Point> points = new HashMap<>();
    private Set<UUID> matching;

    private static ScheduledPlan plan(Activity... dayOne) {
        return days(List.of(dayOne), List.of());
    }

    private static ScheduledPlan days(List<Activity> one, List<Activity> two) {
        return new ScheduledPlan(List.of(new Day(MONDAY, 1, DA_NANG, one, null),
                new Day(MONDAY.plusDays(1), 2, DA_NANG, two, null)), List.of(), List.of());
    }

    private static Activity tuesday(int n, String start, String end) {
        Activity a = at(n, start, end);
        return new Activity(new UUID(2L, n), MONDAY.plusDays(1), a.startTime(), a.endTime(), a.place());
    }

    private List<ScheduledPlan> swap(boolean enoughPlaces, List<ScheduledPlan> plans, SchedulablePlace... pool) {
        return swap(LEG_15, enoughPlaces, plans, pool);
    }

    private List<ScheduledPlan> swap(LegTimes legs, boolean enoughPlaces, List<ScheduledPlan> plans,
                                     SchedulablePlace... pool) {
        return DuplicateSwapper.swap(plans, enoughPlaces, (plan, day) -> List.of(pool),
                (day, old, candidates, accept) -> GapFiller.replace(FRAME, day, old, candidates, accept, BUFFER, LEG_15,
                        legs),
                id -> matching == null || matching.contains(id),
                id -> points.getOrDefault(id, new Point(16.0, 108.0)));
    }

    private static List<Integer> places(ScheduledPlan plan) {
        return plan.days().stream().flatMap(d -> d.activities().stream())
                .map(a -> (int) (a.place().id().getLeastSignificantBits() - placeId(0).getLeastSignificantBits()))
                .toList();
    }

    private static Set<UUID> ids(int... n) {
        return Arrays.stream(n).mapToObj(PlanSchedulerTest::placeId).collect(Collectors.toSet());
    }

    private static final ScheduledPlan DENSE = plan(at(1, "08:00", "09:00"), at(2, "10:00", "11:00"),
            at(3, "13:00", "14:00"));
    private static final ScheduledPlan INSIDE = plan(at(1, "08:00", "09:00"), at(2, "10:00", "11:00"));

    @Test
    void tc01_twoOfTwoShared_oneSwappedInDenserPlan_restKeepsTime() {
        List<ScheduledPlan> r = swap(true, List.of(INSIDE, DENSE), open(9, 60), open(10, 60));

        assertThat(r.get(0)).isEqualTo(INSIDE);
        assertThat(places(r.get(1))).containsExactly(9, 2, 3);
        assertThat(r.get(1).days().get(0).activities()).containsAll(DENSE.days().get(0).activities().subList(1, 3));
        assertThat(r.get(1).days().get(0).activities().get(0).id())
                .isEqualTo(DENSE.days().get(0).activities().get(0).id());
    }

    @Test
    void halfShared_unchanged() {
        List<ScheduledPlan> plans = List.of(DENSE, plan(at(1, "08:00", "09:00"), at(4, "10:00", "11:00")));

        assertThat(swap(true, plans, open(9, 60))).isEqualTo(plans);
    }

    @Test
    void tc02_notEnoughPlaces_sharedPlacesKept() {
        assertThat(swap(false, List.of(INSIDE, DENSE), open(9, 60))).containsExactly(INSIDE, DENSE);
    }

    @Test
    void tc03_retainedShared_neverSwapped() {
        // Nơi giữ lại không tính vào phần dùng chung; nơi chung còn lại (2) nằm ở phương án thưa và dày.
        ScheduledPlan dense = plan(pinned(1, "08:00", "09:00"), at(2, "10:00", "11:00"));
        ScheduledPlan sparse = plan(pinned(1, "08:00", "09:00"), at(2, "10:00", "11:00"));

        List<ScheduledPlan> r = swap(true, List.of(dense, sparse), open(9, 60));

        assertThat(places(r.get(0))).containsExactly(1, 9);
        assertThat(places(r.get(1))).containsExactly(1, 2);
        assertThat(r.get(0).days().get(0).activities().get(0).pinned()).isTrue();
    }

    @Test
    void candidateUsedInAnyPlan_skipped() {
        ScheduledPlan third = plan(at(9, "08:00", "09:00"), at(5, "10:00", "11:00"));

        List<ScheduledPlan> r = swap(true, List.of(DENSE, INSIDE, third), open(3, 60), open(9, 60), open(10, 60));

        assertThat(places(r.get(0))).containsExactly(10, 2, 3);
        assertThat(r.get(2)).isEqualTo(third);
    }

    @Test
    void tc04_placeSharedByAllThree_swappedFirst() {
        // 2 có ở cả ba, 1 chỉ có ở hai: thay 2 trong phương án dày gỡ được hai cặp cùng lúc.
        ScheduledPlan dense = plan(at(1, "08:00", "09:00"), at(2, "10:00", "11:00"), at(3, "13:00", "14:00"));
        ScheduledPlan middle = plan(at(1, "08:00", "09:00"), at(2, "10:00", "11:00"));
        ScheduledPlan sparse = plan(at(2, "10:00", "11:00"));

        List<ScheduledPlan> r = swap(true, List.of(dense, middle, sparse), open(9, 60), open(10, 60));

        assertThat(places(r.get(0))).containsExactly(1, 9, 3);
        assertThat(places(r.get(1))).containsExactly(1, 10);
        assertThat(r.get(2)).isEqualTo(sparse);
    }

    @Test
    void tc05_oldMatchesInterest_onlyMatchingReplacementTaken() {
        matching = ids(1, 2, 3, 10);

        assertThat(places(swap(true, List.of(DENSE, INSIDE), open(9, 60), open(10, 60)).get(0)))
                .containsExactly(10, 2, 3);
        assertThat(swap(true, List.of(DENSE, INSIDE), open(9, 60))).containsExactly(DENSE, INSIDE);
    }

    @Test
    void placeNotMatchingInterest_swappedBeforeMatchingOne() {
        matching = ids(1, 3, 9);

        assertThat(places(swap(true, List.of(DENSE, INSIDE), open(9, 60)).get(0))).containsExactly(1, 9, 3);
    }

    /** 0,009 độ vĩ ≈ 1,0008 km; điểm lệch nằm ở đầu ngày nên quãng đường ngày dài thêm đúng khoảng đó. */
    @Test
    void tc06_dayMoreThanOneKmLonger_skipped() {
        points.put(placeId(9), new Point(16.0091, 108.0));
        points.put(placeId(10), new Point(16.0089, 108.0));

        assertThat(places(swap(true, List.of(DENSE, INSIDE), open(9, 60), open(10, 60)).get(0)))
                .containsExactly(10, 2, 3);
    }

    @Test
    void tc14_moreThanOneKmLonger_routeNotAsked() {
        points.put(placeId(9), new Point(16.0091, 108.0));
        Set<UUID> asked = new HashSet<>();
        LegTimes legs = (a, b) -> {
            asked.add(a.id());
            asked.add(b.id());
            return 15;
        };

        List<ScheduledPlan> r = swap(legs, true, List.of(DENSE, INSIDE), open(9, 60), open(10, 60));

        assertThat(places(r.get(0))).containsExactly(10, 2, 3);
        assertThat(asked).contains(placeId(10)).doesNotContain(placeId(9));
    }

    @Test
    void tc15_placeInOwnUnscheduledSuggestions_nextTaken() {
        ScheduledPlan dense = new ScheduledPlan(DENSE.days(), List.of(new ScheduledPlan.UnscheduledSuggestion(
                open(9, 60), ScheduledPlan.UnscheduledReason.NO_TIME_SLOT, MONDAY)), List.of());

        List<ScheduledPlan> r = swap(true, List.of(dense, INSIDE), open(9, 60), open(10, 60));

        assertThat(places(r.get(0))).containsExactly(10, 2, 3);
        assertThat(r.get(0).unscheduledSuggestions()).isEqualTo(dense.unscheduledSuggestions());
    }

    @Test
    void tc06_dayEndingMoreThan30MinutesEarlier_skipped() {
        ScheduledPlan one = plan(at(1, "08:00", "09:00"));

        assertThat(swap(true, List.of(one, one), open(9, 29))).containsExactly(one, one);
        assertThat(places(swap(true, List.of(one, one), open(9, 30)).get(0))).containsExactly(9);
    }

    @Test
    void tc06_newLongGap_skipped() {
        // Trống 134 phút sau nơi 1; nơi thay ngắn hơn 1 phút làm khoảng trống thành 135 phút.
        ScheduledPlan dense = plan(at(1, "08:00", "09:00"), at(3, "11:14", "12:14"));
        ScheduledPlan sparse = plan(at(1, "08:00", "09:00"));

        List<ScheduledPlan> r = swap(true, List.of(dense, sparse), open(9, 59), open(10, 60));

        assertThat(places(r.get(0))).containsExactly(10, 3);
    }

    @Test
    void tc07_placeOnTwoDays_laterOneSwapped_evenWithoutEnoughPlaces() {
        ScheduledPlan repeats = days(List.of(at(1, "08:00", "09:00")),
                List.of(tuesday(1, "08:00", "09:00"), tuesday(2, "10:00", "11:00")));

        assertThat(places(swap(false, List.of(repeats), open(9, 60)).get(0))).containsExactly(1, 9, 2);
        assertThat(swap(false, List.of(repeats))).containsExactly(repeats);
    }

    @Test
    void repeatReplacement_wouldReuseMoreThanHalf_nextTaken() {
        ScheduledPlan repeats = days(List.of(at(1, "08:00", "09:00")), List.of(tuesday(1, "08:00", "09:00")));
        ScheduledPlan other = plan(at(1, "08:00", "09:00"), at(9, "10:00", "11:00"));

        assertThat(places(swap(true, List.of(repeats, other), open(9, 60), open(10, 60)).get(0)))
                .containsExactly(1, 10);
    }

    @Test
    void noUsableCandidate_everyPlanKept() {
        assertThat(swap(true, List.of(DENSE, INSIDE))).containsExactly(DENSE, INSIDE);
    }
}
