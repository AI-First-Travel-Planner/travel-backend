package com.aitravelplanner.itinerary.domain;

/**
 * Độ tin cậy của {@code place.avg_visit_minutes} (AC-F19, AC-F34.5). Chỉ {@link #VERIFIED} được xếp giờ;
 * {@link #TEST_SEED} là số kiểm thử, chỉ dùng được khi bật cờ dev/test và không bao giờ ở profile {@code prod}.
 */
public enum VisitDurationStatus {
    UNKNOWN, UNVERIFIED, VERIFIED, TEST_SEED;

    /** Thời lượng được phép dùng để xếp giờ; không có ⇒ {@code null}, không gán mặc định. */
    public static Integer usableMinutes(String status, Integer minutes, boolean acceptTestSeed) {
        if (minutes == null || minutes <= 0) {
            return null;
        }
        if (VERIFIED.name().equals(status)) {
            return minutes;
        }
        return acceptTestSeed && TEST_SEED.name().equals(status) ? minutes : null;
    }
}
