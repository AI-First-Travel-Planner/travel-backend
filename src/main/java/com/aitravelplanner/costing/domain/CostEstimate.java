package com.aitravelplanner.costing.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Immutable result following itinerary-api.md v0.1 section 3.8. */
public record CostEstimate(
        boolean isEstimate,
        long totalVnd,
        Long budgetVnd,
        boolean isOverBudget,
        long overBudgetVnd,
        boolean isIncomplete,
        List<String> notIncluded,
        int travelerCountUsed,
        boolean isTravelerCountAssumed,
        List<CategoryEstimate> categories,
        Instant calculatedAt) {

    public CostEstimate {
        if (!isEstimate || totalVnd < 0 || overBudgetVnd < 0 || travelerCountUsed < 1)
            throw new IllegalArgumentException("Invalid cost estimate");
        if (budgetVnd != null && budgetVnd < 0) throw new IllegalArgumentException("Negative budget");
        notIncluded = List.copyOf(Objects.requireNonNull(notIncluded));
        categories = List.copyOf(Objects.requireNonNull(categories));
        Objects.requireNonNull(calculatedAt);
    }

    public enum Category {
        TRANSPORT("transport"), LODGING("lodging"), DINING("dining"),
        ATTRACTION_TICKETS("attraction_tickets"), PARKING("parking"), CONTINGENCY("contingency");
        private final String id;
        Category(String id) { this.id = id; }
        public String id() { return id; }
    }
    public enum Status { KNOWN, PARTIAL, UNKNOWN, NOT_APPLICABLE }
    public record Source(String name, Instant updatedAt) {
        public Source { Objects.requireNonNull(name); if (name.isBlank()) throw new IllegalArgumentException("source name blank"); }
    }
    public record CategoryEstimate(Category category, Long amountVnd, Status status,
                                   boolean basedOnTopChoice, List<Source> sources) {
        public CategoryEstimate {
            Objects.requireNonNull(category);
            Objects.requireNonNull(status);
            sources = List.copyOf(Objects.requireNonNull(sources));
            if (amountVnd != null && amountVnd < 0) throw new IllegalArgumentException("Negative amount");
            if ((status == Status.UNKNOWN || status == Status.NOT_APPLICABLE) && amountVnd != null)
                throw new IllegalArgumentException("Unknown / not-applicable amount must be null");
            if ((status == Status.KNOWN || status == Status.PARTIAL) && amountVnd == null)
                throw new IllegalArgumentException("Known / partial amount must not be null");
        }
    }
}
