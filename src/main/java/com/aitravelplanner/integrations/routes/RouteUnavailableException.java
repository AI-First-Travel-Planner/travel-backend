package com.aitravelplanner.integrations.routes;

/** Dịch vụ tuyến không trả lời được: mạng, quá thời gian, 5xx, phản hồi sai (TASK-030 FR-T030-1). Không lưu đệm. */
public class RouteUnavailableException extends RuntimeException {

    public RouteUnavailableException(String message) {
        super(message);
    }

    public RouteUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
