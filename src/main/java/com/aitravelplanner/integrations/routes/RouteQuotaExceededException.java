package com.aitravelplanner.integrations.routes;

/** Đã gọi đủ ngưỡng trong ngày nên không gửi yêu cầu nào tới nhà cung cấp tuyến (TASK-031 S11, TASK-105 FR-T105-7). */
public class RouteQuotaExceededException extends RouteUnavailableException {

    public RouteQuotaExceededException(String message) {
        super(message);
    }
}
