package com.aitravelplanner.expense.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Một khoản chi đã lưu.
 *
 * @param activityId hoạt động đã gắn, có thể không còn trong lịch
 * @param createdBy  {@code null} khi người ghi đã xoá tài khoản
 */
public record Expense(UUID id, UUID tripId, long amountVnd, ExpenseCategory category, String description,
                      LocalDate date, UUID activityId, UUID createdBy, int version, Instant createdAt) {

    /** Không in mô tả, số tiền. */
    @Override
    public String toString() {
        return "Expense[id=" + id + "]";
    }
}
