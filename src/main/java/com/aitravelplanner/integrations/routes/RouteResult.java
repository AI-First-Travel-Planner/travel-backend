package com.aitravelplanner.integrations.routes;

import java.util.Objects;

/**
 * Kết quả một lần tính tuyến (TASK-030 FR-T030-1): có tuyến kèm giây, mét, đường vẽ {@code polyline5}; hoặc không có
 * tuyến; hoặc ước lượng (TASK-031 FR-T031-3) có giây, mét, không đường vẽ, không lưu đệm. Lỗi dịch vụ không phải kết
 * quả — ném {@link RouteUnavailableException}.
 */
public record RouteResult(Status status, Integer seconds, Integer meters, String polyline5) {

    public enum Status {
        AVAILABLE("available"),
        NO_ROUTE("no_route"),
        ESTIMATED("estimated");

        private final String value;

        Status(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        public static Status fromValue(String value) {
            for (Status s : values()) {
                if (s.value.equals(value)) {
                    return s;
                }
            }
            throw new IllegalArgumentException("unknown route status " + value);
        }
    }

    public RouteResult {
        Objects.requireNonNull(status, "status");
        if (status == Status.AVAILABLE) {
            Objects.requireNonNull(seconds, "seconds");
            Objects.requireNonNull(meters, "meters");
            Objects.requireNonNull(polyline5, "polyline5");
            if (seconds < 0 || meters < 0) {
                throw new IllegalArgumentException("seconds and meters must be >= 0");
            }
        } else if (status == Status.ESTIMATED) {
            Objects.requireNonNull(seconds, "seconds");
            Objects.requireNonNull(meters, "meters");
            if (polyline5 != null) {
                throw new IllegalArgumentException("estimated has no polyline");
            }
            if (seconds < 0 || meters < 0) {
                throw new IllegalArgumentException("seconds and meters must be >= 0");
            }
        } else if (seconds != null || meters != null || polyline5 != null) {
            throw new IllegalArgumentException("no_route has no values");
        }
    }

    public static RouteResult available(int seconds, int meters, String polyline5) {
        return new RouteResult(Status.AVAILABLE, seconds, meters, polyline5);
    }

    public static RouteResult noRoute() {
        return new RouteResult(Status.NO_ROUTE, null, null, null);
    }

    public static RouteResult estimated(int seconds, int meters) {
        return new RouteResult(Status.ESTIMATED, seconds, meters, null);
    }

    /** Có đường vẽ ({@code routeStatus = available}). */
    public boolean isAvailable() {
        return status == Status.AVAILABLE;
    }

    /** Có thời gian và khoảng cách (có tuyến hoặc ước lượng). */
    public boolean hasDuration() {
        return status != Status.NO_ROUTE;
    }
}
