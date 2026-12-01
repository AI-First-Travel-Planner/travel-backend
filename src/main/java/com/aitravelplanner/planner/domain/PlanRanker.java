package com.aitravelplanner.planner.domain;

import com.aitravelplanner.costing.domain.CostEstimate;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * Xếp hạng phương án theo ngân sách (FR-BE-32, BRULE-ATP-17, 47; TASK-010): hàm thuần, không để AI xếp.
 * Không vượt trước vượt · không vượt ⇒ tổng đã biết cao trước · vượt ⇒ vượt ít trước · bằng nhau ⇒ ít khoản
 * "chưa gồm" trước, rồi thứ tự sinh.
 */
public final class PlanRanker {

    public static final int MAX_OPTIONS = 3;

    private static final Comparator<RankCandidate> ORDER = Comparator
            .comparing((RankCandidate c) -> c.costEstimate().isOverBudget())
            .thenComparing(c -> c.costEstimate().isOverBudget()
                    ? c.costEstimate().overBudgetVnd()
                    : -c.costEstimate().totalVnd())
            .thenComparingInt(c -> c.costEstimate().notIncluded().size())
            .thenComparingInt(RankCandidate::generationOrder);

    private PlanRanker() {
    }

    /** @param generationOrder thứ tự sinh, duy nhất trong một lần tạo */
    public record RankCandidate(CostEstimate costEstimate, int generationOrder) {

        public RankCandidate {
            Objects.requireNonNull(costEstimate, "costEstimate");
        }
    }

    /** @param rank 1–3 */
    public record RankedPlan(int rank, RankCandidate candidate) {
    }

    public static List<RankedPlan> rank(List<RankCandidate> candidates) {
        Objects.requireNonNull(candidates, "candidates");
        if (candidates.size() > MAX_OPTIONS) {
            throw new IllegalArgumentException("at most " + MAX_OPTIONS + " plan options");
        }
        Set<Integer> orders = new HashSet<>();
        for (RankCandidate c : candidates) {
            if (!orders.add(c.generationOrder())) {
                throw new IllegalArgumentException("duplicate generationOrder " + c.generationOrder());
            }
        }
        List<RankCandidate> sorted = candidates.stream().sorted(ORDER).toList();
        return IntStream.range(0, sorted.size()).mapToObj(i -> new RankedPlan(i + 1, sorted.get(i))).toList();
    }
}
