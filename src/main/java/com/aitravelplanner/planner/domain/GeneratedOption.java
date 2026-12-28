package com.aitravelplanner.planner.domain;

import com.aitravelplanner.costing.domain.CostEstimate;

import java.util.List;
import java.util.Objects;

/**
 * Một phương án pipeline sinh ra (TASK-011), chưa lưu. TASK-015 lưu thành {@code PlanOption}
 * ({@code itinerary-api.md} §3.2).
 *
 * @param rank        thứ tự theo nhịp đi, dày trước, liên tục từ 1 (TASK-140); không phụ thuộc chi phí
 * @param pace        nhịp đi theo số nơi thật (TASK-138); {@code null} với phương án thay thế
 * @param stayChoices    lựa chọn lưu trú (TASK-028) giống nhau giữa các phương án của một job; ăn uống tính theo
 *                       từng phương án (TASK-043)
 * @param intracityLegs  chặng nội thành theo thứ tự ngày của {@code plan} (TASK-030); rỗng khi không tính tuyến
 */
public record GeneratedOption(int rank, Kind kind, OptionPace pace, ScheduledPlan plan, CostEstimate costEstimate,
                              List<PlanValidator.Warning> warnings, StayChoices.Result stayChoices,
                              List<List<IntracityLeg>> intracityLegs) {

    public GeneratedOption {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(costEstimate, "costEstimate");
        Objects.requireNonNull(stayChoices, "stayChoices");
        warnings = List.copyOf(warnings);
        intracityLegs = intracityLegs == null ? List.of() : intracityLegs.stream().map(List::copyOf).toList();
    }

    /** Chặng nội thành của ngày thứ {@code i} (0-based); rỗng khi không có. */
    public List<IntracityLeg> intracityLegsOfDay(int i) {
        return i < intracityLegs.size() ? intracityLegs.get(i) : List.of();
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
