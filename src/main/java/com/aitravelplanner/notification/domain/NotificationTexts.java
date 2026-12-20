package com.aitravelplanner.notification.domain;

/**
 * Chữ hiển thị ({@code notification-api.md} §3.3), hàm thuần. Không bao giờ chép nội dung bình luận. Chữ có tên người
 * nên không ghi log.
 */
public final class NotificationTexts {

    /** Tài khoản chưa có tên hiển thị. */
    public static final String UNNAMED = "Một người dùng";

    private NotificationTexts() {
    }

    public record Text(String title, String body) {
    }

    /**
     * @param actorName    tên người làm gần nhất; {@code null} hoặc rỗng ⇒ {@link #UNNAMED}
     * @param groupedCount số người trong nhóm gộp (≥ 1)
     * @param optionCount  số phương án ({@code plan.job.completed})
     * @param destination  tên điểm đến của chuyến ({@code plan.job.completed}); {@code null} ⇒ bỏ phần tên
     */
    public static Text inbox(NotificationType type, String actorName, int groupedCount, Integer optionCount,
                             String destination) {
        String name = actorName == null || actorName.isBlank() ? UNNAMED : actorName;
        return switch (type) {
            case PLAN_JOB_COMPLETED -> new Text("Đã có " + (optionCount == null ? 0 : optionCount) + " phương án",
                    destination == null || destination.isBlank() ? "Chọn một để lưu"
                            : "Chuyến " + destination + ", chọn một để lưu");
            case PROFILE_FOLLOWER_NEW -> new Text(name, "đã theo dõi bạn");
            case FEED_LIKE_RECEIVED -> new Text(groupedCount > 1 ? name + " và " + (groupedCount - 1) + " người khác"
                    : name, "đã thích chuyến bạn chia sẻ");
            case FEED_COMMENT_RECEIVED -> new Text(name, "đã bình luận về chuyến bạn chia sẻ");
            case FEED_REPLY_RECEIVED -> new Text(name, "đã trả lời bình luận của bạn");
        };
    }

    /** Câu cố định trên màn khoá (CQ-NT-03): không tên người, không tên chuyến. Dùng khi có đẩy FCM. */
    public static String lockScreen(NotificationType type) {
        return switch (type) {
            case PLAN_JOB_COMPLETED -> "Lịch trình của bạn đã sẵn sàng";
            case PROFILE_FOLLOWER_NEW -> "Bạn có người theo dõi mới";
            case FEED_LIKE_RECEIVED -> "Có người thích chuyến bạn chia sẻ";
            case FEED_COMMENT_RECEIVED -> "Có bình luận mới trên chuyến bạn chia sẻ";
            case FEED_REPLY_RECEIVED -> "Có người trả lời bình luận của bạn";
        };
    }
}
