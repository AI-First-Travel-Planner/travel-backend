package com.aitravelplanner.notification.domain;

/**
 * Công tắc đẩy theo nhóm ({@code notification-api.md} §3.4). Chỉ điều khiển đẩy; hộp luôn ghi (CQ-NT-01, Bình chốt
 * 20/12/2026).
 */
public record NotificationSettings(boolean tripChanges, boolean community, boolean messages) {

    /** Chưa từng lưu: {@code tripChanges} bật, {@code community} tắt (nháp RD CQ-E23), {@code messages} tắt (CR-026). */
    public static final NotificationSettings DEFAULTS = new NotificationSettings(true, false, false);
}
