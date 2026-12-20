package com.aitravelplanner.notification.domain;

import java.time.Duration;

/** Hằng nghiệp vụ của hộp thông báo ({@code notification-api.md} §1.3, §3.7). */
public final class NotificationRules {

    /** Giữ 90 ngày. */
    public static final Duration RETENTION = Duration.ofDays(90);
    /** Tối đa 200 thông báo mới nhất mỗi người. */
    public static final int MAX_PER_RECIPIENT = 200;
    /** Chống lặp: cùng người, cùng loại, cùng đối tượng trong 24 giờ (thích, theo dõi). */
    public static final Duration DEDUPE_WINDOW = Duration.ofHours(24);
    /** Gộp lượt thích trong 5 phút kể từ thông báo đầu, khi thông báo đó chưa đọc. */
    public static final Duration LIKE_GROUP_WINDOW = Duration.ofMinutes(5);

    private NotificationRules() {
    }
}
