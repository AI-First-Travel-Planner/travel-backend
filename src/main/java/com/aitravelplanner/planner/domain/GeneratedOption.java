package com.aitravelplanner.planner.domain;

import com.aitravelplanner.costing.domain.CostEstimate;

import java.util.List;
import java.util.Objects;

/**
 * Một phương án pipeline sinh ra (TASK-011), chưa lưu. TASK-015 lưu thành {@code PlanOption}
 * ({@code itinerary-api.md} §3.2).
 *
 * @param rank        1–3 theo {@code PlanRanker}
 * @param stayChoices lựa chọn lưu trú/ăn uống (TASK-028), giống nhau giữa các phương án của một job
 */
public record GeneratedOption(int rank, Kind kind, ScheduledPlan plan, CostEstimate costEstimate,
                              List<PlanValidator.Warning> warnings, StayChoices.Result stayChoices) {

    public GeneratedOption {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(costEstimate, "costEstimate");
        Objects.requireNonNull(stayChoices, "stayChoices");
        warnings = List.copyOf(warnings);
    }

    /** {@code PlanOption.kind}. Chỉ có {@code VALID} tới khi có phương án thay thế (FR-BE-25). */
    public enum Kind {
        VALID("valid"),
        ALTERNATIVE("alternative");

        private final String value;

        Kind(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }
}
