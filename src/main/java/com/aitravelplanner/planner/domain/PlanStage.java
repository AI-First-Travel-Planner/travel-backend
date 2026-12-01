package com.aitravelplanner.planner.domain;

/** Giai đoạn của job tạo phương án ({@code itinerary-api.md} §3.1 {@code PlanJob.stage}), theo đúng thứ tự. */
public enum PlanStage {
    ANALYZING_REQUEST("analyzing_request"),
    LOADING_PLACE_DATA("loading_place_data"),
    GENERATING_CANDIDATES("generating_candidates"),
    VALIDATING_AND_COSTING("validating_and_costing");

    private final String value;

    PlanStage(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }
}
