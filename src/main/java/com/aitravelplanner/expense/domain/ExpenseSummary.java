package com.aitravelplanner.expense.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonValue;

import java.math.BigInteger;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** {@code ExpenseSummary} ({@code expense-api.md} §3.1), tính lại từ khoản chi mỗi lần đọc. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ExpenseSummary(UUID tripId, long totalSpentVnd, long expenseCount, Budget budget, List<Day> byDay,
                             List<ByCategory> byCategory) {

    public enum Threshold {
        NONE("none"),
        REACHED_80("reached_80"),
        EXCEEDED_100("exceeded_100");

        private final String value;

        Threshold(String value) {
            this.value = value;
        }

        @JsonValue
        public String value() {
            return value;
        }
    }

    public record Budget(long spendingBudgetVnd, long usedPercent, long remainingVnd, Threshold threshold) {
    }

    public record Day(LocalDate date, long spentVnd) {
    }

    public record ByCategory(ExpenseCategory category, long spentVnd) {
    }

    /** Tổng của một ngày và một nhóm, từ CSDL. */
    public record Part(LocalDate date, ExpenseCategory category, long spentVnd, long count) {
    }

    /** @param spendingBudgetVnd {@code null} khi chưa đặt */
    public static ExpenseSummary of(UUID tripId, Long spendingBudgetVnd, List<Part> parts) {
        long total = 0;
        long count = 0;
        Map<LocalDate, Long> days = new TreeMap<>();
        Map<ExpenseCategory, Long> categories = new TreeMap<>();
        for (Part p : parts) {
            total += p.spentVnd();
            count += p.count();
            days.merge(p.date(), p.spentVnd(), Long::sum);
            categories.merge(p.category(), p.spentVnd(), Long::sum);
        }
        return new ExpenseSummary(tripId, total, count, budget(spendingBudgetVnd, total),
                days.entrySet().stream().map(e -> new Day(e.getKey(), e.getValue())).toList(),
                categories.entrySet().stream().map(e -> new ByCategory(e.getKey(), e.getValue()))
                        .sorted(Comparator.comparingLong(ByCategory::spentVnd).reversed()).toList());
    }

    /** Ngưỡng mà lần ghi vừa làm chạm thêm so với {@code before}; {@code null} khi không chạm ngưỡng mới. */
    public Threshold crossedSince(ExpenseSummary before) {
        if (budget == null || before.budget == null) {
            return null;
        }
        return budget.threshold().compareTo(before.budget.threshold()) > 0 ? budget.threshold() : null;
    }

    private static Budget budget(Long budget, long total) {
        if (budget == null) {
            return null;
        }
        // BigInteger: ngân sách không có trần, nhân 80 có thể tràn long.
        BigInteger spent = BigInteger.valueOf(total).multiply(BigInteger.valueOf(100));
        BigInteger limit = BigInteger.valueOf(budget);
        Threshold threshold = total >= budget ? Threshold.EXCEEDED_100
                : spent.compareTo(limit.multiply(BigInteger.valueOf(80))) >= 0 ? Threshold.REACHED_80 : Threshold.NONE;
        return new Budget(budget, spent.divide(limit).longValue(), budget - total, threshold);
    }
}
