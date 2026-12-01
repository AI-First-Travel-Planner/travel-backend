package com.aitravelplanner.planner.domain;

import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.costing.domain.CostEstimate.CostCategory;
import com.aitravelplanner.planner.domain.PlanRanker.RankCandidate;
import com.aitravelplanner.planner.domain.PlanRanker.RankedPlan;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-010 · FR-T010-5 · AC-BE-32.1 → 32.5 · BRULE-ATP-17, 47. */
class PlanRankerTest {

    static final long BUDGET = 10_000_000L;

    static RankCandidate candidate(int order, long total, CostCategory... notIncluded) {
        boolean over = total > BUDGET;
        CostEstimate e = new CostEstimate(true, total, BUDGET, over, over ? total - BUDGET : 0L,
                notIncluded.length > 0, List.of(notIncluded), 2, false, List.of(), Instant.EPOCH);
        return new RankCandidate(e, order);
    }

    static List<Integer> orderOfRanks(List<RankedPlan> ranked) {
        return ranked.stream().map(r -> r.candidate().generationOrder()).toList();
    }

    @Test
    void withinBudgetBeforeOverBudget() {
        List<RankedPlan> r = PlanRanker.rank(List.of(candidate(1, 10_500_000L), candidate(2, 7_000_000L)));

        assertThat(orderOfRanks(r)).containsExactly(2, 1);
        assertThat(r).extracting(RankedPlan::rank).containsExactly(1, 2);
        assertThat(r.get(1).candidate().costEstimate().overBudgetVnd()).isEqualTo(500_000L);
    }

    @Test
    void allOverBudget_leastOverFirst() {
        List<RankedPlan> r = PlanRanker.rank(List.of(candidate(1, 12_000_000L), candidate(2, 11_000_000L)));

        assertThat(orderOfRanks(r)).containsExactly(2, 1);
    }

    @Test
    void allWithinBudget_highestTotalFirst() {
        List<RankedPlan> r = PlanRanker.rank(List.of(candidate(1, 7_000_000L), candidate(2, 9_000_000L)));

        assertThat(orderOfRanks(r)).containsExactly(2, 1);
    }

    @Test
    void incompleteEstimate_rankedByKnownTotal() {
        List<RankedPlan> r = PlanRanker.rank(List.of(candidate(1, 7_000_000L),
                candidate(2, 8_000_000L, CostCategory.ATTRACTION_TICKETS)));

        assertThat(orderOfRanks(r)).containsExactly(2, 1);
    }

    @Test
    void sameTotal_fewerNotIncludedFirst_thenGenerationOrder() {
        List<RankedPlan> r = PlanRanker.rank(List.of(
                candidate(1, 8_000_000L, CostCategory.ATTRACTION_TICKETS, CostCategory.PARKING),
                candidate(2, 8_000_000L),
                candidate(3, 8_000_000L, CostCategory.PARKING)));

        assertThat(orderOfRanks(r)).containsExactly(2, 3, 1);

        List<RankedPlan> tie = PlanRanker.rank(List.of(candidate(3, 8_000_000L), candidate(1, 8_000_000L)));
        assertThat(orderOfRanks(tie)).containsExactly(1, 3);
    }

    @Test
    void sameOverage_fewerNotIncludedFirst() {
        List<RankedPlan> r = PlanRanker.rank(List.of(
                candidate(1, 11_000_000L, CostCategory.LODGING), candidate(2, 11_000_000L)));

        assertThat(orderOfRanks(r)).containsExactly(2, 1);
    }

    @Test
    void mixedThree_fullOrder() {
        List<RankedPlan> r = PlanRanker.rank(List.of(
                candidate(1, 10_200_000L), candidate(2, 6_000_000L), candidate(3, 9_500_000L)));

        assertThat(orderOfRanks(r)).containsExactly(3, 2, 1);
        assertThat(r).extracting(RankedPlan::rank).containsExactly(1, 2, 3);
    }

    @Test
    void atMostThreeCandidates_uniqueGenerationOrder() {
        assertThatThrownBy(() -> PlanRanker.rank(List.of(candidate(1, 1L), candidate(2, 1L), candidate(3, 1L),
                candidate(4, 1L)))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlanRanker.rank(List.of(candidate(1, 1L), candidate(1, 2L))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(PlanRanker.rank(List.of())).isEmpty();
    }
}
