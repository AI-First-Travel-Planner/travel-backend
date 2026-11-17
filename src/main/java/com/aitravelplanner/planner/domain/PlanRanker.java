package com.aitravelplanner.planner.domain;

import com.aitravelplanner.costing.domain.CostEstimate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Deterministic ranking, itinerary-api.md section 3.2. No AI decisions. */
public final class PlanRanker {
    private PlanRanker() { }

    public record Candidate(CostEstimate costEstimate, int generationOrder) {
        public Candidate {
            Objects.requireNonNull(costEstimate);
            if (generationOrder < 0) throw new IllegalArgumentException("Negative generationOrder");
        }
    }
    public record RankedOption(int rank, Candidate candidate) { }

    public static List<RankedOption> rank(List<Candidate> candidates) {
        Objects.requireNonNull(candidates);
        if (candidates.size() > 3) throw new IllegalArgumentException("At most 3 plan options");
        Set<Integer> orders = new HashSet<>();
        for (Candidate candidate : candidates) {
            Objects.requireNonNull(candidate);
            if (!orders.add(candidate.generationOrder()))
                throw new IllegalArgumentException("Duplicate generationOrder");
        }
        Comparator<Candidate> comparator = (a, b) -> {
            int byOver = Boolean.compare(a.costEstimate().isOverBudget(), b.costEstimate().isOverBudget());
            if (byOver != 0) return byOver;
            int byCost = a.costEstimate().isOverBudget()
                    ? Long.compare(a.costEstimate().overBudgetVnd(), b.costEstimate().overBudgetVnd())
                    : Long.compare(b.costEstimate().totalVnd(), a.costEstimate().totalVnd());
            if (byCost != 0) return byCost;
            int byMissing = Integer.compare(a.costEstimate().notIncluded().size(), b.costEstimate().notIncluded().size());
            return byMissing != 0 ? byMissing : Integer.compare(a.generationOrder(), b.generationOrder());
        };
        List<Candidate> ordered = candidates.stream().sorted(comparator).toList();
        return java.util.stream.IntStream.range(0, ordered.size())
                .mapToObj(i -> new RankedOption(i + 1, ordered.get(i))).toList();
    }
}
