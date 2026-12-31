package com.aitravelplanner.expense.application;

import com.aitravelplanner.expense.domain.ExpenseCategory;
import com.aitravelplanner.expense.domain.ExpenseSummary;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Dữ liệu trả cho App ({@code expense-api.md} §3). Luôn trả đủ field, kể cả khi {@code null}. */
public final class ExpenseViews {

    private ExpenseViews() {
    }

    public record Person(UUID accountId, String displayName) {

        @Override
        public String toString() {
            return "Person[accountId=" + accountId + "]";
        }
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Item(UUID id, long amountVnd, ExpenseCategory category, String description, LocalDate date,
                       UUID activityId, Person createdBy, Instant createdAt, int version) {

        @Override
        public String toString() {
            return "Item[id=" + id + "]";
        }
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record BudgetAlert(ExpenseSummary.Threshold crossed) {
    }

    public record Saved(Item expense, ExpenseSummary summary, BudgetAlert budgetAlert) {
    }

    public record Deleted(UUID id, Instant deletedAt, ExpenseSummary summary) {
    }

    public record Page(List<Item> items, int limit, int offset, long total) {
    }
}
