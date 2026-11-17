package com.aitravelplanner.planner.domain;

import com.aitravelplanner.costing.domain.CostEstimate;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import static com.aitravelplanner.planner.domain.PlanRanker.*;
import static com.aitravelplanner.costing.domain.CostEstimate.*;
import static org.junit.jupiter.api.Assertions.*;

class PlanRankerTest {
    private static CostEstimate estimate(long total, long budget, int missing) {
        List<CategoryEstimate> unknown = missing == 0 ? List.of() :
                List.of(new CategoryEstimate(Category.ATTRACTION_TICKETS, null, Status.UNKNOWN, false, List.of()));
        if (missing > 1) unknown = List.of(
                new CategoryEstimate(Category.ATTRACTION_TICKETS, null, Status.UNKNOWN, false, List.of()),
                new CategoryEstimate(Category.TRANSPORT, null, Status.UNKNOWN, false, List.of()));
        return new CostEstimate(true, total, budget, total > budget, Math.max(0L, total - budget),
                missing > 0, unknown.stream().map(c -> c.category().id()).toList(), 1, false, List.of(), Instant.EPOCH);
    }
    @Test void withinBudgetBeforeOverBudget_andHighestWithinFirst() {
        Candidate a = new Candidate(estimate(200, 300, 0), 0);
        Candidate b = new Candidate(estimate(400, 300, 0), 1);
        Candidate c = new Candidate(estimate(290, 300, 0), 2);
        List<RankedOption> ranked = rank(List.of(a, b, c));
        assertEquals(List.of(c, a, b), ranked.stream().map(RankedOption::candidate).toList());
        assertEquals(List.of(1, 2, 3), ranked.stream().map(RankedOption::rank).toList());
    }
    @Test void leastOverBudgetFirst() {
        Candidate a = new Candidate(estimate(550, 300, 0), 0);
        Candidate b = new Candidate(estimate(320, 300, 0), 1);
        Candidate c = new Candidate(estimate(400, 300, 0), 2);
        assertEquals(List.of(b, c, a), rank(List.of(a, b, c)).stream().map(RankedOption::candidate).toList());
    }
    @Test void equalTotal_prefersFewerMissing_thenGenerationOrder() {
        Candidate a = new Candidate(estimate(250, 300, 2), 0);
        Candidate b = new Candidate(estimate(250, 300, 0), 2);
        Candidate c = new Candidate(estimate(250, 300, 0), 1);
        assertEquals(List.of(c, b, a), rank(List.of(a, b, c)).stream().map(RankedOption::candidate).toList());
    }
    @Test void rejectsMoreThanThreeOrDuplicateGenerationOrder() {
        Candidate a = new Candidate(estimate(1, 5, 0), 0);
        assertThrows(IllegalArgumentException.class, () -> rank(List.of(a, a)));
        assertThrows(IllegalArgumentException.class, () -> rank(List.of(a, a, a, a)));
        assertTrue(rank(List.of()).isEmpty());
    }
}
