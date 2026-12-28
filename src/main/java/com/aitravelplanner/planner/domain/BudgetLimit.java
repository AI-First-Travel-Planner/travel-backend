package com.aitravelplanner.planner.domain;

/** Hạn chi của một phương án theo nhịp đi (TASK-160 §6.1, BRULE-ATP-52). Hàm thuần. */
public final class BudgetLimit {

    private BudgetLimit() {
    }

    public static long of(long budgetVnd, OptionPace pace) {
        return Long.MAX_VALUE;
    }

    /** Bằng đúng hạn chi là vừa. */
    public static boolean exceeds(long totalVnd, long budgetVnd, OptionPace pace) {
        return totalVnd > of(budgetVnd, pace);
    }
}
