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

    private static MealSlots wide(int dayIndex, int days, String departure, String ret, String startToday) {
        return MealSlots.of(dayIndex, days, time(departure), time(ret), true, time(startToday));
    }

    private static LocalTime time(String hhmm) {
        return hhmm == null ? null : LocalTime.parse(hhmm);
    }

    @Test
    void task162_tc05_longerTrip_departureKeepsAllMeals() {
        assertThat(wide(1, 3, "15:00", null, null)).isEqualTo(MealSlots.ALL);
    }

    @Test
    void task162_oneDayTrip_departureCutsMeals() {
        assertThat(wide(1, 1, "15:00", null, null)).isEqualTo(new MealSlots(false, true, false, true));
        assertThat(wide(1, 1, "09:00", null, null).breakfast()).isTrue();
        assertThat(wide(1, 1, "09:01", null, null).breakfast()).isFalse();
        // Chuyến trong ngày có giờ đi: theo giờ đi, không theo giờ tạo.
        assertThat(wide(1, 1, "08:00", null, "15:00")).isEqualTo(MealSlots.ALL);
    }

    @Test
    void task162_tc06_breakfastNeeds45MinutesBeforeReturn() {
        assertThat(wide(3, 3, null, "07:44", null)).isEqualTo(new MealSlots(false, false, false, true));
        assertThat(wide(3, 3, null, "07:45", null)).isEqualTo(new MealSlots(false, false, true, true));
        assertThat(wide(3, 3, null, "07:00", null)).isEqualTo(new MealSlots(false, false, false, false));
    }

    @Test
    void task162_tc15_startsToday_onlyMealsLeft() {
        assertThat(wide(1, 3, "18:00", null, "15:00")).isEqualTo(new MealSlots(false, true, false, true));
        assertThat(wide(1, 3, "18:00", null, "22:00")).isEqualTo(new MealSlots(false, false, false, false));
        assertThat(wide(1, 3, null, null, "09:00")).isEqualTo(MealSlots.ALL);
        assertThat(wide(1, 3, null, null, "09:30").breakfast()).isFalse();
        assertThat(wide(1, 3, null, null, "13:00").lunch()).isTrue();
        assertThat(wide(1, 3, null, null, "13:30").lunch()).isFalse();
        assertThat(wide(2, 3, null, null, "15:00")).isEqualTo(MealSlots.ALL);
    }

    @Test
    void task162_ac12_flagOff_sameAsOldRule() {
        for (String departure : new String[] {null, "06:00", "09:01", "13:30", "15:00", "20:30"}) {
            for (String ret : new String[] {null, "07:44", "07:59", "13:00", "18:00"}) {
                for (int day = 1; day <= 2; day++) {
                    assertThat(MealSlots.of(day, 2, time(departure), time(ret), false, LocalTime.of(15, 0)))
                            .isEqualTo(MealSlots.of(day, 2, time(departure), time(ret)));
                }
            }
        }
    }
}
