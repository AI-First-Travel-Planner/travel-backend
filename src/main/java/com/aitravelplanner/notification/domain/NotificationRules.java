package com.aitravelplanner.notification.domain;

import java.time.Duration;

/** Hằng nghiệp vụ của hộp thông báo ({@code notification-api.md} §1.3, §3.7). */
public final class NotificationRules {

    /** Giữ 90 ngày. */
    public static final Duration RETENTION = Duration.ofDays(90);
    /** Tối đa 200 thông báo mới nhất mỗi người; tin nhắn có 200 dòng riêng (CR-026). */
    public static final int MAX_PER_RECIPIENT = 200;
    /** Chống lặp: cùng người, cùng loại, cùng đối tượng trong 24 giờ (thích, theo dõi). */
    public static final Duration DEDUPE_WINDOW = Duration.ofHours(24);
    /** Gộp lượt thích trong 5 phút kể từ thông báo đầu, khi thông báo đó chưa đọc. */
    public static final Duration LIKE_GROUP_WINDOW = Duration.ofMinutes(5);
    /** Gộp tin nhắn của một cuộc trong 5 phút kể từ tin đầu, khi chưa đọc tới tin cuối của nhóm (CR-026). */
    public static final Duration CHAT_GROUP_WINDOW = Duration.ofMinutes(5);
    /** Tối đa 60 lần đẩy mỗi giờ mỗi người; vượt ⇒ chỉ ghi hộp. Tin nhắn đếm riêng, cùng mức (CR-026). */
    public static final int MAX_PUSH_PER_HOUR = 60;
    /** Đẩy chưa gửi được sau 1 giờ kể từ lúc tạo ⇒ bỏ (§3.6). */
    public static final Duration PUSH_GIVE_UP = Duration.ofHours(1);
    /** Chờ trước lần thử lại thứ 1, 2, 3, 4 (ADR-E12 mục 4); hết ⇒ bỏ. */
    public static final java.util.List<Duration> PUSH_RETRY_DELAYS = java.util.List.of(Duration.ofSeconds(30),
            Duration.ofMinutes(2), Duration.ofMinutes(8), Duration.ofMinutes(30));
    /** Hạn giữ dòng hàng chờ khi bộ gửi nhận việc (ADR-E12 mục 3). */
    public static final Duration PUSH_LEASE = Duration.ofSeconds(60);
    /** Gỡ máy 60 ngày không có {@code PUT} (CQ-NT-04). */
    public static final Duration DEVICE_IDLE = Duration.ofDays(60);
    /** Dòng hàng chờ xoá chậm nhất sau 24 giờ (§3.7). */
    public static final Duration OUTBOX_MAX_AGE = Duration.ofHours(24);

    /** Chờ trước lần thử lại kế tiếp sau {@code attempts} lần đã thử; hết ⇒ {@code null}. */
    public static Duration retryDelay(int attempts) {
        return attempts >= 1 && attempts <= PUSH_RETRY_DELAYS.size() ? PUSH_RETRY_DELAYS.get(attempts - 1) : null;
    }

    private NotificationRules() {
    }
}
