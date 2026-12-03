package com.aitravelplanner.itinerary.domain;

/** Kết quả API-31. */
public enum DelayRisk {
    /** Không có hoạt động nào để trễ, hoặc người dùng đang ở đúng địa điểm. */
    NONE,
    /** Đã quá giờ bắt đầu của hoạt động đang tới mà người dùng chưa ở gần địa điểm. */
    HIGH,
    /** Chưa tới giờ bắt đầu — cần thời gian di chuyển (dữ liệu tuyến) mới kết luận được. */
    UNKNOWN
}
