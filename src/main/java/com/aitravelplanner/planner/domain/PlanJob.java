package com.aitravelplanner.planner.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Lượt tạo phương án ({@code itinerary-api.md} §3.1, TASK-015).
 *
 * @param stage       chỉ khi {@code RUNNING}
 * @param optionCount 1–3, chỉ khi {@code SUCCEEDED}
 * @param failureCode mã {@code PLANNER_*} (§4.2), chỉ khi {@code FAILED}
 */
public record PlanJob(UUID id, UUID tripId, Kind kind, Status status, PlanStage stage, Integer optionCount,
                      String failureCode, CancelReason cancelReason, Instant createdAt, Instant startedAt,
                      Instant finishedAt) {

    public enum Kind {
        INITIAL("initial"),
        REGENERATE("regenerate");

        private final String value;

        Kind(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static Kind of(String value) {
            return parse(values(), value, Kind::value);
        }
    }

    public enum Status {
        QUEUED("queued"),
        RUNNING("running"),
        SUCCEEDED("succeeded"),
        FAILED("failed"),
        CANCELLED("cancelled");

        private final String value;

        Status(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static Status of(String value) {
            return parse(values(), value, Status::value);
        }
    }

    public enum CancelReason {
        TRIP_CHANGED("trip_changed"),
        USER_REQUEST("user_request");

        private final String value;

        CancelReason(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static CancelReason of(String value) {
            return value == null ? null : parse(values(), value, CancelReason::value);
        }
    }

    public static PlanStage stageOf(String value) {
        return value == null ? null : parse(PlanStage.values(), value, PlanStage::value);
    }

    private static <E> E parse(E[] values, String value, java.util.function.Function<E, String> name) {
        for (E e : values) {
            if (name.apply(e).equals(value)) {
                return e;
            }
        }
        throw new IllegalArgumentException("unknown value: " + value);
    }

    public Optional<String> failure() {
        return Optional.ofNullable(failureCode);
    }
}
