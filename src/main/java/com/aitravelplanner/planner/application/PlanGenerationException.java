package com.aitravelplanner.planner.application;

/**
 * Thất bại của pipeline sinh phương án (TASK-011 §7). TASK-015 ghi thành {@code PlanJob.failure}
 * ({@code itinerary-api.md} §4.2). Không bao giờ kèm phương án rỗng giả (AC-AI-03.6).
 */
public class PlanGenerationException extends RuntimeException {

    private final Failure failure;

    public PlanGenerationException(Failure failure, String detail) {
        super(failure.code() + ": " + detail);
        this.failure = failure;
    }

    public Failure failure() {
        return failure;
    }

    public enum Failure {
        AI_UNAVAILABLE("PLANNER_AI_UNAVAILABLE"),
        NO_OPTION("PLANNER_NO_OPTION"),
        PLACE_DATA_UNAVAILABLE("PLANNER_PLACE_DATA_UNAVAILABLE");

        private final String code;

        Failure(String code) {
            this.code = code;
        }

        public String code() {
            return code;
        }
    }
}
