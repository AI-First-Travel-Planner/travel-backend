package com.aitravelplanner.trip.domain;

/**
 * Trạng thái nạp place của một điểm đến. {@code NONE}: chưa nạp lần nào · {@code PENDING}: đang nạp nền ·
 * {@code READY}: có dữ liệu, lập lịch được nếu có place · {@code FAILED}: lần nạp gần nhất lỗi, nạp lại được.
 */
public enum PlaceSyncStatus {
    NONE,
    PENDING,
    READY,
    FAILED
}
