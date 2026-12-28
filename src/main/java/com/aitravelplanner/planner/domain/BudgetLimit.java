package com.aitravelplanner.planner.domain;

/** Hạn chi của một phương án theo nhịp đi (TASK-160 §6.1, BRULE-ATP-52). Hàm thuần. */
public final class BudgetLimit {

    private BudgetLimit() {
    }

    /** "Khám phá nhiều" được vượt tối đa 20% ngân sách, làm tròn xuống; nhịp khác không được vượt. */
    public static long of(long budgetVnd, OptionPace pace) {
        if (pace != OptionPace.PACKED) {
            return budgetVnd;
        }
        long extra = budgetVnd / 5;
        return budgetVnd > Long.MAX_VALUE - extra ? Long.MAX_VALUE : budgetVnd + extra;
    }

    /** Bằng đúng hạn chi là vừa. */
    public static boolean exceeds(long totalVnd, long budgetVnd, OptionPace pace) {
        return totalVnd > of(budgetVnd, pace);
    }
}
