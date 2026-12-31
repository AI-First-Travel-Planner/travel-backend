package com.aitravelplanner.expense;

import com.aitravelplanner.expense.domain.ExpenseCategory;
import com.aitravelplanner.expense.domain.ExpenseSummary;
import com.aitravelplanner.expense.domain.ExpenseSummary.ByCategory;
import com.aitravelplanner.expense.domain.ExpenseSummary.Day;
import com.aitravelplanner.expense.domain.ExpenseSummary.Part;
import com.aitravelplanner.expense.domain.ExpenseSummary.Threshold;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-219 TC-01 · {@code expense-api.md} §3.1, §3.4. */
class ExpenseSummaryTest {

    static final UUID TRIP = UUID.randomUUID();
    static final LocalDate D1 = LocalDate.of(2027, 1, 10);
    static final LocalDate D2 = LocalDate.of(2027, 1, 11);

    static ExpenseSummary spent(Long budget, long total) {
        return ExpenseSummary.of(TRIP, budget,
                total == 0 ? List.of() : List.of(new Part(D1, ExpenseCategory.FOOD, total, 1)));
    }

    @Test
    void groupsByDayAscending_andByCategoryLargestFirst() {
        ExpenseSummary s = ExpenseSummary.of(TRIP, 5_000_000L, List.of(
                new Part(D2, ExpenseCategory.FOOD, 950_000, 2), new Part(D1, ExpenseCategory.FOOD, 150_000, 1),
                new Part(D1, ExpenseCategory.TRANSPORT, 1_050_000, 3)));

        assertThat(s.totalSpentVnd()).isEqualTo(2_150_000);
        assertThat(s.expenseCount()).isEqualTo(6);
        assertThat(s.byDay()).containsExactly(new Day(D1, 1_200_000), new Day(D2, 950_000));
        assertThat(s.byCategory()).containsExactly(new ByCategory(ExpenseCategory.FOOD, 1_100_000),
                new ByCategory(ExpenseCategory.TRANSPORT, 1_050_000));
        assertThat(s.budget().usedPercent()).isEqualTo(43);
        assertThat(s.budget().remainingVnd()).isEqualTo(2_850_000);
        assertThat(s.budget().threshold()).isEqualTo(Threshold.NONE);
    }

    @Test
    void noBudget_isNull_notZero() {
        assertThat(spent(null, 100).budget()).isNull();
        assertThat(spent(null, 0).totalSpentVnd()).isZero();
    }

    @Test
    void thresholds_areExact() {
        assertThat(spent(1_000_001L, 800_000).budget().threshold()).isEqualTo(Threshold.NONE);
        assertThat(spent(1_000_000L, 800_000).budget().threshold()).isEqualTo(Threshold.REACHED_80);
        assertThat(spent(1_000_000L, 999_999).budget().threshold()).isEqualTo(Threshold.REACHED_80);
        assertThat(spent(1_000_000L, 999_999).budget().usedPercent()).isEqualTo(99);
        assertThat(spent(1_000_000L, 1_000_000).budget().threshold()).isEqualTo(Threshold.EXCEEDED_100);
        assertThat(spent(1_000_000L, 1_500_000).budget().remainingVnd()).isEqualTo(-500_000);
        assertThat(spent(Long.MAX_VALUE, 1).budget().threshold()).isEqualTo(Threshold.NONE);
    }

    @Test
    void crossed_onlyWhenReachingAHigherThreshold() {
        assertThat(spent(5_000_000L, 4_050_000).crossedSince(spent(5_000_000L, 3_900_000)))
                .isEqualTo(Threshold.REACHED_80);
        assertThat(spent(5_000_000L, 4_100_000).crossedSince(spent(5_000_000L, 4_050_000))).isNull();
        assertThat(spent(5_000_000L, 6_000_000).crossedSince(spent(5_000_000L, 0))).isEqualTo(Threshold.EXCEEDED_100);
        assertThat(spent(5_000_000L, 4_000_000).crossedSince(spent(5_000_000L, 6_000_000))).isNull();
        assertThat(spent(null, 100).crossedSince(spent(null, 0))).isNull();
    }
}
