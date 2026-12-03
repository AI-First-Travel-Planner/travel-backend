package com.aitravelplanner.trip.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.aitravelplanner.trip.domain.DestinationRanker.Candidate;
import com.aitravelplanner.trip.domain.DestinationRanker.Criteria;
import com.aitravelplanner.trip.domain.DestinationRanker.Ranked;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DestinationRankerTest {

    private static Candidate c(String name, Long avgDaily, Double meters, String... interests) {
        return new Candidate(UUID.nameUUIDFromBytes(name.getBytes()), name, avgDaily, meters, List.of(interests));
    }

    private static List<String> names(List<Ranked> ranked) {
        return ranked.stream().map(r -> r.candidate().name()).toList();
    }

    @Test
    void estimatedCost_isDailyTimesDaysTimesPeople_unknownStaysNull() {
        assertThat(DestinationRanker.estimatedCost(500_000L, 2, 3)).isEqualTo(3_000_000L);
        assertThat(DestinationRanker.estimatedCost(null, 2, 3)).isNull();
    }

    @Test
    void budgetTierBeatsDistance_withinThenUnknownThenOver() {
        List<Ranked> ranked = DestinationRanker.rank(List.of(
                c("Over-nearest", 2_000_000L, 1_000.0),
                c("Unknown-near", null, 5_000.0),
                c("Within-far", 500_000L, 300_000.0)), new Criteria(3_000_000L, 2, 2));

        assertThat(names(ranked)).containsExactly("Within-far", "Unknown-near", "Over-nearest");
        assertThat(ranked.get(0).budgetFit()).isEqualTo(BudgetFit.WITHIN);
        assertThat(ranked.get(0).estimatedCost()).isEqualTo(2_000_000L);
        assertThat(ranked.get(0).overBudgetBy()).isNull();
        assertThat(ranked.get(1).budgetFit()).isEqualTo(BudgetFit.UNKNOWN);
        assertThat(ranked.get(1).estimatedCost()).isNull();
        assertThat(ranked.get(2).budgetFit()).isEqualTo(BudgetFit.OVER);
        assertThat(ranked.get(2).estimatedCost()).isEqualTo(8_000_000L);
        assertThat(ranked.get(2).overBudgetBy()).isEqualTo(5_000_000L);
    }

    @Test
    void costEqualToBudget_isWithin() {
        Ranked r = DestinationRanker.rank(List.of(c("Exact", 750_000L, null)), new Criteria(3_000_000L, 2, 2)).get(0);
        assertThat(r.budgetFit()).isEqualTo(BudgetFit.WITHIN);
    }

    @Test
    void sameTier_moreInterestsFirst_thenNearer_unknownDistanceLast_thenName() {
        List<Ranked> ranked = DestinationRanker.rank(List.of(
                c("B-no-location", null, null, "food"),
                c("A-no-location", null, null, "food"),
                c("Near-one-interest", null, 2_000.0, "food"),
                c("Far-two-interests", null, 400_000.0, "food", "nature"),
                c("Nearer-one-interest", null, 1_000.0, "nature")), new Criteria(1_000_000L, 1, 1));

        assertThat(names(ranked)).containsExactly("Far-two-interests", "Nearer-one-interest", "Near-one-interest",
                "A-no-location", "B-no-location");
    }

    @Test
    void noBudget_budgetFitIsNull_costStillEstimatedWhenKnown() {
        List<Ranked> ranked = DestinationRanker.rank(List.of(
                c("Far", 400_000L, 90_000.0),
                c("Near", null, 10_000.0)), new Criteria(null, 3, 2));

        assertThat(names(ranked)).containsExactly("Near", "Far");
        assertThat(ranked).allSatisfy(r -> assertThat(r.budgetFit()).isNull());
        assertThat(ranked.get(1).estimatedCost()).isEqualTo(2_400_000L);
    }
}
