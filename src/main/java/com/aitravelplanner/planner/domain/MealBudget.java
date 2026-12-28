package com.aitravelplanner.planner.domain;

import java.math.BigInteger;

/** Mức trần giá mỗi suất ăn, chỉ để xếp thứ tự quán (TASK-159 §6, BRULE-ATP-28). Hàm thuần. */
public final class MealBudget {

    static final int DINING_PERCENT = 40;
    static final int MEALS_PER_DAY = 3;

    private MealBudget() {
    }

    /** Ngân sách × 40% ÷ (số người × số ngày lịch × 3 bữa), làm tròn xuống. */
    public static long capPerMeal(long budgetVnd, int travelers, int calendarDays) {
        return BigInteger.valueOf(budgetVnd).multiply(BigInteger.valueOf(DINING_PERCENT))
                .divide(BigInteger.valueOf(100L * MEALS_PER_DAY * travelers * calendarDays)).longValueExact();
    }
}
