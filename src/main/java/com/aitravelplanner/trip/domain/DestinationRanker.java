package com.aitravelplanner.trip.domain;

import com.aitravelplanner.common.text.TextFold;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Xếp hạng gợi ý điểm đến — hàm thuần, không I/O (rule 03 luật 2). Thứ tự:
 * hợp ngân sách ({@code WITHIN → UNKNOWN → OVER}) → khớp nhiều sở thích hơn → gần hơn (chưa biết khoảng cách xếp
 * sau) → tên. Chi phí = {@code avgDailyCostPerPerson × days × people}; chưa biết ⇒ {@code null}, không đoán.
 */
public final class DestinationRanker {

    private DestinationRanker() {
    }

    /** {@code distanceMeters = null}: người dùng không gửi vị trí. */
    public record Candidate(UUID id, String name, Long avgDailyCostPerPerson, Double distanceMeters,
                            List<String> matchedInterests) {
        public Candidate {
            matchedInterests = matchedInterests == null ? List.of() : List.copyOf(matchedInterests);
        }
    }

    /** {@code budget = null}: không xét ngân sách ({@code budgetFit} của mọi kết quả là {@code null}). */
    public record Criteria(Long budget, int days, int people) {
    }

    public record Ranked(Candidate candidate, BudgetFit budgetFit, Long estimatedCost, Long overBudgetBy) {
    }

    public static Long estimatedCost(Long avgDailyCostPerPerson, int days, int people) {
        if (avgDailyCostPerPerson == null) {
            return null;
        }
        return Math.multiplyExact(Math.multiplyExact(avgDailyCostPerPerson, (long) days), (long) people);
    }

    public static List<Ranked> rank(Collection<Candidate> candidates, Criteria criteria) {
        return candidates.stream()
                .map(c -> evaluate(c, criteria))
                .sorted(ORDER)
                .toList();
    }

    private static Ranked evaluate(Candidate c, Criteria criteria) {
        Long cost = estimatedCost(c.avgDailyCostPerPerson(), criteria.days(), criteria.people());
        if (criteria.budget() == null) {
            return new Ranked(c, null, cost, null);
        }
        if (cost == null) {
            return new Ranked(c, BudgetFit.UNKNOWN, null, null);
        }
        if (cost <= criteria.budget()) {
            return new Ranked(c, BudgetFit.WITHIN, cost, null);
        }
        return new Ranked(c, BudgetFit.OVER, cost, cost - criteria.budget());
    }

    private static final Comparator<Ranked> ORDER = Comparator
            .comparingInt((Ranked r) -> r.budgetFit() == null ? 0 : r.budgetFit().ordinal())
            .thenComparing(r -> r.candidate().matchedInterests().size(), Comparator.reverseOrder())
            .thenComparing(r -> r.candidate().distanceMeters(), Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(r -> TextFold.fold(r.candidate().name()))
            .thenComparing(r -> r.candidate().id());
}
