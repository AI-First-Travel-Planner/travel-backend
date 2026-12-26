package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;

import java.util.List;
import java.util.Map;

/** Chấm đầu ra của một lần gọi AI trước khi pipeline sửa hay bù (EVAL-06, TASK-116 §6). Hàm thuần. */
final class PlannerOutputScorer {

    static final int EXPECTED_OPTIONS = 3;
    static final int EXTRAS_PER_DAY = 3;

    enum Metric {
        WELL_FORMED, IDS_VALID, RIGHT_PLACE, NO_RETAINED, NO_REPEAT, NO_EMPTY_DAY, EXTRA_OK, OPTIONS_DIFFER;

        String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /**
     * @param passed   chỉ số không áp dụng cho lần gọi này thì không có trong map
     * @param problems lý do trượt, mỗi dòng bắt đầu bằng tên chỉ số
     */
    record Score(Map<Metric, Boolean> passed, List<String> problems) {
    }

    private PlannerOutputScorer() {
    }

    /** @param error lý do lần gọi lỗi, {@code null} khi có đầu ra */
    static Score score(PlannerRequest request, PlannerResponse response, String error) {
        return new Score(Map.of(), List.of());
    }
}
