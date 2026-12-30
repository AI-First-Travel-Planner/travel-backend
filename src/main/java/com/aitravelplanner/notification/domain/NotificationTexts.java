package com.aitravelplanner.notification.domain;

/**
 * Chữ hiển thị ({@code notification-api.md} §3.3), hàm thuần. Không bao giờ chép nội dung bình luận. Chữ có tên người
 * nên không ghi log.
 */
public final class NotificationTexts {

    /** Tài khoản chưa có tên hiển thị. */
    public static final String UNNAMED = "Một người dùng";
    private static final String NEW_MESSAGE = "Bạn có tin nhắn mới";

    private NotificationTexts() {
    }

    public record Text(String title, String body) {
    }

    /**
     * @param actorName    tên người làm gần nhất; {@code null} hoặc rỗng ⇒ {@link #UNNAMED}
     * @param groupedCount số người trong nhóm gộp, với tin nhắn là số tin (≥ 1)
     * @param optionCount  số phương án ({@code plan.job.completed})
     * @param destination  tên điểm đến của chuyến ({@code plan.job.completed}); {@code null} ⇒ bỏ phần tên
     */
    public static Text inbox(NotificationType type, String actorName, int groupedCount, Integer optionCount,
                             String destination) {
        return inbox(type, actorName, groupedCount, optionCount, destination, false);
    }

    /** @param checkIn thông báo về bài check-in; {@code false} ⇒ chuyến được chia sẻ hoặc không phải bài (TASK-188) */
    public static Text inbox(NotificationType type, String actorName, int groupedCount, Integer optionCount,
                             String destination, boolean checkIn) {
        String name = actorName == null || actorName.isBlank() ? UNNAMED : actorName;
        return switch (type) {
            case PLAN_JOB_COMPLETED -> new Text("Đã có " + (optionCount == null ? 0 : optionCount) + " phương án",
                    destination == null || destination.isBlank() ? "Chọn một để lưu"
                            : "Chuyến " + destination + ", chọn một để lưu");
            case PROFILE_FOLLOWER_NEW -> new Text(name, "đã theo dõi bạn");
            case FEED_LIKE_RECEIVED -> new Text(groupedCount > 1 ? name + " và " + (groupedCount - 1) + " người khác"
                    : name, checkIn ? "đã thích bài check-in của bạn" : "đã thích chuyến bạn chia sẻ");
            case FEED_COMMENT_RECEIVED -> new Text(name,
                    checkIn ? "đã bình luận về bài check-in của bạn" : "đã bình luận về chuyến bạn chia sẻ");
            case FEED_REPLY_RECEIVED -> new Text(name, "đã trả lời bình luận của bạn");
            case CHAT_MESSAGE_RECEIVED -> new Text("Tin nhắn",
                    groupedCount > 1 ? "Bạn có " + groupedCount + " tin nhắn mới" : NEW_MESSAGE);
        };
    }

    /** Câu cố định trên màn khoá (CQ-NT-03): không tên người, không tên chuyến. Dùng khi có đẩy FCM. */
    public static String lockScreen(NotificationType type) {
        return lockScreen(type, false);
    }

    /** @param checkIn như ở {@link #inbox(NotificationType, String, int, Integer, String, boolean)} */
    public static String lockScreen(NotificationType type, boolean checkIn) {
        return switch (type) {
            case PLAN_JOB_COMPLETED -> "Lịch trình của bạn đã sẵn sàng";
            case PROFILE_FOLLOWER_NEW -> "Bạn có người theo dõi mới";
            case FEED_LIKE_RECEIVED -> checkIn ? "Có người thích bài check-in của bạn"
                    : "Có người thích chuyến bạn chia sẻ";
            case FEED_COMMENT_RECEIVED -> checkIn ? "Có bình luận mới trên bài check-in của bạn"
                    : "Có bình luận mới trên chuyến bạn chia sẻ";
            case FEED_REPLY_RECEIVED -> "Có người trả lời bình luận của bạn";
            case CHAT_MESSAGE_RECEIVED -> NEW_MESSAGE;
        };
    }
}
