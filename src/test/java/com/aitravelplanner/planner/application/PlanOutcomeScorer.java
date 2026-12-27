package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.planner.domain.GeneratedOption;
import com.aitravelplanner.planner.domain.OptionPace;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Chấm các phương án cuối cùng sau khi pipeline cắt, thay và lấp địa điểm (EVAL-06, TASK-139 §10). Hàm thuần. */
final class PlanOutcomeScorer {

    record Stop(UUID placeId, boolean retained) {
    }

    record Option(OptionPace pace, Map<Integer, List<Stop>> days) {
    }

    record Outcome(int optionCount, Boolean allPaces, int pairs, int reusingPairs, int options, int repeatingOptions,
                   int days, int daysOverTarget) {
    }

    record Tally(int runs, Map<Integer, Integer> optionCounts, Map<String, Map<String, Integer>> metrics) {
    }

    private PlanOutcomeScorer() {
    }

    static Option option(GeneratedOption option) {
        throw new UnsupportedOperationException();
    }

    static Outcome score(PlannerRequest request, List<Option> options) {
        throw new UnsupportedOperationException();
    }

    static Tally tally(List<Outcome> outcomes) {
        throw new UnsupportedOperationException();
    }

    static boolean isNetworkError(String error) {
        throw new UnsupportedOperationException();
    }
}
