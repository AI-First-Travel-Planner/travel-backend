package com.aitravelplanner.planner.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-160 §6.1 — hạn chi của từng nhịp đi. */
class BudgetLimitTest {

    @Test
    void tc01_packedUpTo120Percent_othersWithinBudget() {
        assertThat(BudgetLimit.of(3_000_000L, OptionPace.PACKED)).isEqualTo(3_600_000L);
        assertThat(BudgetLimit.of(3_000_000L, OptionPace.BALANCED)).isEqualTo(3_000_000L);
        assertThat(BudgetLimit.of(3_000_000L, OptionPace.RELAXED)).isEqualTo(3_000_000L);
    }

    @Test
    void roundsDown_andHandlesLargeBudget() {
        assertThat(BudgetLimit.of(9L, OptionPace.PACKED)).isEqualTo(10L);
        assertThat(BudgetLimit.of(1L, OptionPace.PACKED)).isEqualTo(1L);
        assertThat(BudgetLimit.of(Long.MAX_VALUE, OptionPace.PACKED)).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    void tc02_equalToLimitIsWithin() {
        assertThat(BudgetLimit.exceeds(3_600_000L, 3_000_000L, OptionPace.PACKED)).isFalse();
        assertThat(BudgetLimit.exceeds(3_600_001L, 3_000_000L, OptionPace.PACKED)).isTrue();
        assertThat(BudgetLimit.exceeds(3_000_000L, 3_000_000L, OptionPace.BALANCED)).isFalse();
        assertThat(BudgetLimit.exceeds(3_000_001L, 3_000_000L, OptionPace.BALANCED)).isTrue();
    }
}
