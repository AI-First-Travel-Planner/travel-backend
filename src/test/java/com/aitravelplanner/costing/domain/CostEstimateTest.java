package com.aitravelplanner.costing.domain;

import com.aitravelplanner.costing.domain.CostEstimate.CategoryCost;
import com.aitravelplanner.costing.domain.CostEstimate.CostCategory;
import com.aitravelplanner.costing.domain.CostEstimate.CostStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-038 · FR-T038-1, 4 · AC-BE-31.6 — cờ chi phí chưa gồm chặng liên tỉnh. */
class CostEstimateTest {

    static final List<CategoryCost> CATEGORIES = List.of(
            new CategoryCost(CostCategory.LODGING, 1_200_000L, CostStatus.KNOWN, true, List.of()),
            new CategoryCost(CostCategory.CONTINGENCY, 120_000L, CostStatus.KNOWN, false, List.of()));

    static CostEstimate complete() {
        return new CostEstimate(true, 1_320_000L, 5_000_000L, false, 0L, false, List.of(), 2, false, CATEGORIES,
                Instant.EPOCH);
    }

    /** TC-01: cờ bật ép {@code isIncomplete}, không đổi tổng, vượt ngân sách, "chưa gồm", các nhóm. */
    @Test
    void tc01_excludingIntercity_forcesIncomplete_keepsTotals() {
        CostEstimate base = complete();

        CostEstimate flagged = base.excludingIntercityTransport();

        assertThat(base.excludesIntercityTransport()).isFalse();
        assertThat(flagged.excludesIntercityTransport()).isTrue();
        assertThat(flagged.isIncomplete()).isTrue();
        assertThat(flagged.totalVnd()).isEqualTo(base.totalVnd());
        assertThat(flagged.overBudgetVnd()).isEqualTo(base.overBudgetVnd());
        assertThat(flagged.isOverBudget()).isEqualTo(base.isOverBudget());
        assertThat(flagged.notIncluded()).isEqualTo(base.notIncluded()).isEmpty();
        assertThat(flagged.categories()).isEqualTo(base.categories());
        assertThat(flagged.calculatedAt()).isEqualTo(base.calculatedAt());
    }

    /** TC-02: cờ bật mà {@code isIncomplete = false} là trạng thái sai. */
    @Test
    void tc02_flagWithoutIncomplete_rejected() {
        assertThatThrownBy(() -> new CostEstimate(true, 1_320_000L, 5_000_000L, false, 0L, false, true, List.of(), 2,
                false, CATEGORIES, Instant.EPOCH)).isInstanceOf(IllegalArgumentException.class);
    }
}
