package com.aitravelplanner.costing.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Chi phí ước tính của một phương án, đúng field {@code itinerary-api.md} §3.8 (TASK-010). Mọi số là VND số nguyên.
 * Thiếu ≠ 0: nhóm không biết khoản nào có {@code amountVnd = null}.
 *
 * @param excludesIntercityTransport có chặng liên tỉnh chưa tính tiền vào tổng ⇒ {@code isIncomplete} phải
 *                                   {@code true} (TASK-038, {@code itinerary-api.md} v0.7)
 */
public record CostEstimate(boolean isEstimate, long totalVnd, long budgetVnd, boolean isOverBudget,
                           long overBudgetVnd, boolean isIncomplete, boolean excludesIntercityTransport,
                           List<CostCategory> notIncluded, int travelerCountUsed, boolean isTravelerCountAssumed,
                           List<CategoryCost> categories, Instant calculatedAt) {

    public CostEstimate {
        notIncluded = List.copyOf(Objects.requireNonNull(notIncluded, "notIncluded"));
        categories = List.copyOf(Objects.requireNonNull(categories, "categories"));
        Objects.requireNonNull(calculatedAt, "calculatedAt");
        if (totalVnd < 0 || budgetVnd < 0 || overBudgetVnd < 0 || travelerCountUsed < 1) {
            throw new IllegalArgumentException("invalid cost estimate");
        }
        if (excludesIntercityTransport && !isIncomplete) {
            throw new IllegalArgumentException("excludesIntercityTransport requires isIncomplete");
        }
    }

    /** Ước tính chưa xét chặng liên tỉnh: cờ {@code false}. */
    public CostEstimate(boolean isEstimate, long totalVnd, long budgetVnd, boolean isOverBudget, long overBudgetVnd,
                        boolean isIncomplete, List<CostCategory> notIncluded, int travelerCountUsed,
                        boolean isTravelerCountAssumed, List<CategoryCost> categories, Instant calculatedAt) {
        this(isEstimate, totalVnd, budgetVnd, isOverBudget, overBudgetVnd, isIncomplete, false, notIncluded,
                travelerCountUsed, isTravelerCountAssumed, categories, calculatedAt);
    }

    /**
     * Cùng ước tính, ghi là chưa gồm chi phí chặng liên tỉnh: bật cờ và {@code isIncomplete}; tổng, vượt ngân sách,
     * "chưa gồm" giữ nguyên (AC-BE-31.6).
     */
    public CostEstimate excludingIntercityTransport() {
        return new CostEstimate(isEstimate, totalVnd, budgetVnd, isOverBudget, overBudgetVnd, true, true, notIncluded,
                travelerCountUsed, isTravelerCountAssumed, categories, calculatedAt);
    }

    public enum CostCategory {
        TRANSPORT("transport"),
        LODGING("lodging"),
        DINING("dining"),
        ATTRACTION_TICKETS("attraction_tickets"),
        PARKING("parking"),
        CONTINGENCY("contingency");

        private final String value;

        CostCategory(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public enum CostStatus {
        KNOWN("known"),
        PARTIAL("partial"),
        UNKNOWN("unknown"),
        NOT_APPLICABLE("not_applicable");

        private final String value;

        CostStatus(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        /** Nhóm có khoản thiếu giá ⇒ vào dòng "chưa gồm". */
        public boolean isMissing() {
            return this == PARTIAL || this == UNKNOWN;
        }
    }

    /** @param updatedAt {@code null} khi nguồn không cung cấp */
    public record Source(String name, Instant updatedAt) {

        public Source {
            Objects.requireNonNull(name, "name");
        }
    }

    /** @param amountVnd phần đã biết; {@code null} khi {@code UNKNOWN} hoặc {@code NOT_APPLICABLE} */
    public record CategoryCost(CostCategory category, Long amountVnd, CostStatus status, boolean basedOnTopChoice,
                               List<Source> sources) {

        public CategoryCost {
            Objects.requireNonNull(category, "category");
            Objects.requireNonNull(status, "status");
            sources = List.copyOf(Objects.requireNonNull(sources, "sources"));
            boolean hasAmount = status == CostStatus.KNOWN || status == CostStatus.PARTIAL;
            if (hasAmount != (amountVnd != null) || (amountVnd != null && amountVnd < 0)) {
                throw new IllegalArgumentException("amountVnd does not match status " + status);
            }
        }
    }
}
