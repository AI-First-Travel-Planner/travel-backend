package com.aitravelplanner.integrations.push;

/** Kết quả gửi một thông điệp (ADR-E12 mục 4). */
public enum PushResult {
    /** Đã giao cho FCM. */
    SENT,
    /** Lỗi tạm (mạng, {@code UNAVAILABLE}, {@code INTERNAL}, {@code QUOTA_EXCEEDED}): thử lại sau. */
    RETRY,
    /** Token chết ({@code UNREGISTERED}, {@code SENDER_ID_MISMATCH}): gỡ máy, không thử lại. */
    TOKEN_DEAD,
    /** Lỗi khác ({@code INVALID_ARGUMENT}…): bỏ thông điệp, giữ máy. */
    DROP
}
