package com.aitravelplanner.itinerary.domain;

/** {@code recommendation_log.recommendation_type} — lưu bằng {@link #name()}. */
public enum RecommendationType {
    /** API-16 */
    PLACE,
    /** API-17 */
    RESTAURANT,
    /** API-18 */
    HOTEL,
    /** API-19 */
    TRANSPORT,
    /** API-10 theo tài liệu v3.0 (code hiện vẫn ghi activity_log). */
    ITINERARY_FEEDBACK
}
