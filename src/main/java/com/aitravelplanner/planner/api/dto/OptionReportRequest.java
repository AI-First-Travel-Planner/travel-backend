package com.aitravelplanner.planner.api.dto;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Body {@code POST …/options/{optionId}/report} ({@code itinerary-api.md} v0.4 §2.5). {@code reason} nhận dạng
 * {@link JsonNode} để sai kiểu trả {@code 422 PLANNER_REPORT_INVALID} tại trường (TASK-019 FR-T019-3), không phải
 * {@code 400}. Field lạ bị bỏ qua. Không in lý do ra log.
 */
public record OptionReportRequest(JsonNode reason) {

    @Override
    public String toString() {
        return "OptionReportRequest[]";
    }
}
