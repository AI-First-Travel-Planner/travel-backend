package com.aitravelplanner.notification;

import com.aitravelplanner.notification.domain.NotificationTexts;
import com.aitravelplanner.notification.domain.NotificationType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-068 · {@code notification-api.md} §3.3. */
class NotificationTextsTest {

    // TC-14
    @Test
    void inboxTexts() {
        assertThat(NotificationTexts.inbox(NotificationType.FEED_LIKE_RECEIVED, "Hà", 3, null, null))
                .isEqualTo(new NotificationTexts.Text("Hà và 2 người khác", "đã thích chuyến bạn chia sẻ"));
        assertThat(NotificationTexts.inbox(NotificationType.FEED_LIKE_RECEIVED, "Hà", 1, null, null).title())
                .isEqualTo("Hà");
        assertThat(NotificationTexts.inbox(NotificationType.PROFILE_FOLLOWER_NEW, null, 1, null, null))
                .isEqualTo(new NotificationTexts.Text("Một người dùng", "đã theo dõi bạn"));
        assertThat(NotificationTexts.inbox(NotificationType.PROFILE_FOLLOWER_NEW, "  ", 1, null, null).title())
                .isEqualTo("Một người dùng");
        assertThat(NotificationTexts.inbox(NotificationType.PLAN_JOB_COMPLETED, null, 1, 3, "Đà Lạt"))
                .isEqualTo(new NotificationTexts.Text("Đã có 3 phương án", "Chuyến Đà Lạt, chọn một để lưu"));
        assertThat(NotificationTexts.inbox(NotificationType.FEED_REPLY_RECEIVED, "An", 1, null, null).body())
                .isEqualTo("đã trả lời bình luận của bạn");
    }

    // TC-15: màn khoá không có tên người, tên chuyến (CQ-NT-03)
    @Test
    void lockScreenIsGeneric() {
        assertThat(NotificationTexts.lockScreen(NotificationType.FEED_COMMENT_RECEIVED))
                .isEqualTo("Có bình luận mới trên chuyến bạn chia sẻ");
        assertThat(NotificationTexts.lockScreen(NotificationType.PLAN_JOB_COMPLETED))
                .isEqualTo("Lịch trình của bạn đã sẵn sàng");
    }

    // TASK-204: tin nhắn không nêu tên người, không chép chữ của tin
    @Test
    void chatMessageIsGeneric() {
        assertThat(NotificationTexts.inbox(NotificationType.CHAT_MESSAGE_RECEIVED, "Hà", 1, null, null))
                .isEqualTo(new NotificationTexts.Text("Tin nhắn", "Bạn có tin nhắn mới"));
        assertThat(NotificationTexts.inbox(NotificationType.CHAT_MESSAGE_RECEIVED, "Hà", 3, null, null))
                .isEqualTo(new NotificationTexts.Text("Tin nhắn", "Bạn có 3 tin nhắn mới"));
        assertThat(NotificationTexts.lockScreen(NotificationType.CHAT_MESSAGE_RECEIVED))
                .isEqualTo("Bạn có tin nhắn mới");
    }

    // TASK-188: bài check-in có câu riêng; loại khác không đổi
    @Test
    void checkInPostHasOwnWording() {
        assertThat(NotificationTexts.inbox(NotificationType.FEED_LIKE_RECEIVED, "Hà", 2, null, null, true))
                .isEqualTo(new NotificationTexts.Text("Hà và 1 người khác", "đã thích bài check-in của bạn"));
        assertThat(NotificationTexts.inbox(NotificationType.FEED_COMMENT_RECEIVED, "Hà", 1, null, null, true).body())
                .isEqualTo("đã bình luận về bài check-in của bạn");
        assertThat(NotificationTexts.lockScreen(NotificationType.FEED_LIKE_RECEIVED, true))
                .isEqualTo("Có người thích bài check-in của bạn");
        assertThat(NotificationTexts.lockScreen(NotificationType.FEED_COMMENT_RECEIVED, true))
                .isEqualTo("Có bình luận mới trên bài check-in của bạn");
        assertThat(NotificationTexts.lockScreen(NotificationType.FEED_REPLY_RECEIVED, true))
                .isEqualTo("Có người trả lời bình luận của bạn");
    }
}
