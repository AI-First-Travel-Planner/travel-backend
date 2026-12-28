package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.DayOrderOptimizer.Point;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.TicketReducer.Change;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.aitravelplanner.planner.domain.GapFillerTest.LEG_15;
import static com.aitravelplanner.planner.domain.GapFillerTest.at;
import static com.aitravelplanner.planner.domain.GapFillerTest.open;
import static com.aitravelplanner.planner.domain.GapFillerTest.pinned;
import static com.aitravelplanner.planner.domain.GapFillerTest.plan;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.BUFFER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.CREATED_EARLIER;
import static com.aitravelplanner.planner.domain.GapFillerTest.EVERY_DAY;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.frame;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.placeId;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.placeOpen;
import static com.aitravelplanner.planner.domain.GapFillerTest.t;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-160 §6.3 — thay điểm có vé đắt. Mọi chặng 15 phút, mọi nơi cùng toạ độ, khớp sở thích nếu không nói khác. */
class TicketReducerTest {

    private static final TripFrame FRAME = frame(1, null, null, CREATED_EARLIER);
    /** Vé: 1 ⇒ 90.000, 2 ⇒ 500.000, 3 ⇒ miễn phí. */
    private static final ScheduledPlan PLAN = plan(at(1, "08:00", "09:00"), at(2, "10:00", "11:00"),
            at(3, "15:00", "16:00"));

    private final Map<UUID, Long> tickets = new HashMap<>(Map.of(placeId(1), 90_000L, placeId(2), 500_000L,
            placeId(3), 0L, placeId(9), 0L, placeId(10), 250_000L));
    private final Set<UUID> notMatching = new HashSet<>();
    private final Set<UUID> tried = new HashSet<>();

    private Optional<Change> next(List<ScheduledPlan> plans, SchedulablePlace... pool) {
        return TicketReducer.next(plans, 0, tried, tickets::get, (plan, day) -> List.of(pool),
                (day, old, candidates, accept) -> GapFiller.replace(FRAME, day, old, candidates, accept, BUFFER, LEG_15,
                        LEG_15), id -> !notMatching.contains(id), id -> new Point(16.0, 108.0));
    }

    private static List<Integer> places(ScheduledPlan plan) {
        return plan.days().get(0).activities().stream()
                .map(a -> (int) (a.place().id().getLeastSignificantBits() - placeId(0).getLeastSignificantBits()))
                .toList();
    }

    @Test
    void tc05_mostExpensiveFirst_oneAtATime_othersKept() {
        Change change = next(List.of(PLAN), open(9, 60), open(10, 60)).orElseThrow();

        assertThat(places(change.plan())).containsExactly(1, 9, 3);
        assertThat(change.replaced()).isEqualTo(PLAN.days().get(0).activities().get(1));
        List<Activity> before = PLAN.days().get(0).activities();
        assertThat(change.plan().days().get(0).activities()).contains(before.get(0), before.get(2));
        assertThat(change.plan().days().get(0).activities().get(1).id()).isEqualTo(before.get(1).id());
    }

    @Test
    void halfOfOldPriceIsAllowed_justAboveIsNot() {
        assertThat(places(next(List.of(PLAN), open(10, 60)).orElseThrow().plan())).containsExactly(1, 10, 3);

        tickets.put(placeId(10), 250_001L);
        tried.clear();
        assertThat(next(List.of(PLAN), open(10, 60))).isEmpty();
    }

    @Test
    void tc06_unusableCandidates_neverUsed() {
        tickets.put(placeId(11), null); // chưa có giá
        tickets.put(placeId(12), 300_000L);
        tickets.put(placeId(13), 0L); // không khớp sở thích
        tickets.put(placeId(14), 0L); // mở buổi tối
        notMatching.add(placeId(13));

        assertThat(next(List.of(PLAN), open(11, 60), open(12, 60), open(13, 60),
                placeOpen(14, 60, t("22:00"), t("23:00"), EVERY_DAY))).isEmpty();
        assertThat(tried).containsExactlyInAnyOrder(placeId(1), placeId(2));
    }

    @Test
    void placeWithoutPriceOrFree_neverReplaced() {
        tickets.put(placeId(1), null);
        tickets.put(placeId(2), 0L);

        assertThat(next(List.of(PLAN), open(9, 60))).isEmpty();
        assertThat(tried).isEmpty();
    }

    @Test
    void tc07_retainedKept_nextExpensiveReplaced() {
        ScheduledPlan plan = plan(at(1, "08:00", "09:00"), pinned(2, "10:00", "11:00"));

        assertThat(places(next(List.of(plan), open(9, 60)).orElseThrow().plan())).containsExactly(9, 2);
    }

    @Test
    void tc08_candidateMakingPairReuseMoreThanHalf_skipped() {
        // Phương án kia có 3 và 9: thay 2 bằng 9 thì chung cả hai nơi của nó.
        ScheduledPlan other = plan(at(3, "08:00", "09:00"), at(9, "10:00", "11:00"));
        tickets.put(placeId(8), 0L);

        assertThat(places(next(List.of(PLAN, other), open(9, 60), open(8, 60)).orElseThrow().plan()))
                .containsExactly(1, 8, 3);
    }

    @Test
    void triedPlace_skipped() {
        tried.add(placeId(2));

        assertThat(places(next(List.of(PLAN), open(9, 60)).orElseThrow().plan())).containsExactly(9, 2, 3);
    }
}
