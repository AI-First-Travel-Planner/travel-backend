package com.aitravelplanner.costing.domain;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-080 §6 "Ngày thiếu giờ", TC-04 · bữa nào có trong ngày theo giờ đi, giờ về. */
class MealSlotsTest {

    @Test
    void middleDay_allMeals() {
        assertThat(MealSlots.of(2, 3, LocalTime.of(15, 0), LocalTime.of(7, 0))).isEqualTo(MealSlots.ALL);
    }

    @Test
    void tc04_departAt15_noLunch_noBreakfast() {
        assertThat(MealSlots.of(1, 3, LocalTime.of(15, 0), null))
                .isEqualTo(new MealSlots(false, true, false, true));
    }

    @Test
    void tc04_returnAt15_noDinner() {
        assertThat(MealSlots.of(3, 3, null, LocalTime.of(15, 0)))
                .isEqualTo(new MealSlots(true, false, true, true));
    }

    @Test
    void tc04_returnAt07_nothing() {
        assertThat(MealSlots.of(3, 3, null, LocalTime.of(7, 0)))
                .isEqualTo(new MealSlots(false, false, false, false));
    }

    @Test
    void lessThan60MinutesInWindow_noMeal_departAt0900_keepsBreakfast() {
        assertThat(MealSlots.of(1, 2, LocalTime.of(13, 30), null).lunch()).isFalse();
        assertThat(MealSlots.of(1, 2, LocalTime.of(13, 0), null).lunch()).isTrue();
        assertThat(MealSlots.of(1, 2, LocalTime.of(9, 0), null).breakfast()).isTrue();
        assertThat(MealSlots.of(1, 2, LocalTime.of(9, 1), null).breakfast()).isFalse();
    }
}
