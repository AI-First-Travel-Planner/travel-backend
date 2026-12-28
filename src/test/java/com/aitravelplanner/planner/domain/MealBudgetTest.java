package com.aitravelplanner.planner.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-159 §6 — mức trần mỗi suất ăn. */
class MealBudgetTest {

    @Test
    void tc03_fortyPercentOfBudget_overTravelersDaysAndThreeMeals() {
        assertThat(MealBudget.capPerMeal(5_400_000L, 2, 3)).isEqualTo(120_000L);
        assertThat(MealBudget.capPerMeal(5_400_000L, 1, 3)).isEqualTo(240_000L);
    }

    @Test
    void roundsDown_andHandlesLargeBudget() {
        assertThat(MealBudget.capPerMeal(100L, 1, 1)).isEqualTo(13L);
        assertThat(MealBudget.capPerMeal(Long.MAX_VALUE, 1, 1)).isPositive();
    }
}
