package com.aitravelplanner.notification.application;

import com.aitravelplanner.chat.application.ChatEvents;
import com.aitravelplanner.chat.application.ChatNotificationQueries;
import com.aitravelplanner.chat.application.ChatNotificationQueries.MemberState;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.notification.domain.NotificationRules;
import com.aitravelplanner.notification.domain.NotificationType;
import com.aitravelplanner.notification.persistence.NotificationRepository;
import com.aitravelplanner.notification.persistence.NotificationRepository.ChatGroup;
import com.aitravelplanner.notification.persistence.PushOutboxRepository;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;

/**
 * Ghi hộp và hàng chờ đẩy của tin nhắn riêng ({@code notification-api.md} v0.2 §1.3, TASK-204). Khác
 * {@link NotificationRecorder}: chạy ngay trong giao dịch gửi tin, nên tin, hộp, hàng chờ cùng còn hoặc cùng mất. Người
 * phát đã khoá dòng cuộc, nên mốc đọc không đổi giữa chừng; khoá người nhận luôn lấy sau khoá cuộc.
 */
@Component
public class ChatNotificationRecorder {

    private static final NotificationType TYPE = NotificationType.CHAT_MESSAGE_RECEIVED;

    private final NotificationRepository notifications;
    private final PushOutboxRepository outbox;
    private final PushEnqueuer push;
    private final ChatNotificationQueries chat;

    public ChatNotificationRecorder(NotificationRepository notifications, PushOutboxRepository outbox,
                                    PushEnqueuer push, ChatNotificationQueries chat) {
        this.notifications = notifications;
        this.outbox = outbox;
        this.push = push;
        this.chat = chat;
    }

    @EventListener
    public void on(ChatEvents.MessageCreated e) {
        // Khoá người nhận theo một thứ tự: hai tin của hai nhóm cùng người không khoá chéo.
        e.recipientIds().stream().sorted(Comparator.comparing(UUID::toString)).forEach(r -> record(e, r));
    }

    private void record(ChatEvents.MessageCreated e, UUID recipient) {
        MemberState member = chat.stateOf(e.conversationId(), recipient).orElse(null);
        if (member == null) {
            return;
        }
        notifications.lockRecipient(recipient);
        Optional<ChatGroup> group = notifications.findChatGroup(recipient, e.conversationId(), member.lastReadSeq(),
                e.at().minus(NotificationRules.CHAT_GROUP_WINDOW));
        UUID id;
        if (group.isPresent()) {
            id = group.get().id();
            notifications.addMessage(id, e.seq());
        } else {
            id = UuidV7.next();
            notifications.insertChat(id, recipient, e.conversationId(), e.tripId() == null ? e.senderId() : null,
                    e.seq(), e.at());
        }
        notifications.addActor(id, e.senderId(), e.at());
        // Mỗi nhóm đẩy tối đa một lần; tin đầu chưa đủ điều kiện thì tin sau có thể là lần đầu.
        if (!member.isMuted() && !group.map(ChatGroup::isPushed).orElse(false)) {
            push.enqueue(id, recipient, TYPE, e.at());
        }
        if (group.isEmpty()) {
            notifications.trimChat(recipient, NotificationRules.MAX_PER_RECIPIENT);
        }
    }

    /** Đọc tới tin cuối của nhóm ⇒ nhóm kết thúc, bỏ lượt đẩy chưa gửi. {@code readAt} của dòng hộp giữ nguyên. */
    @EventListener
    public void on(ChatEvents.ConversationRead e) {
        outbox.deleteForConversation(e.accountId(), e.conversationId(), e.lastReadSeq());
    }

    @EventListener
    public void on(ChatEvents.GroupLeft e) {
        outbox.deleteForConversation(e.accountId(), e.conversationId(), Long.MAX_VALUE);
    }

    @EventListener
    public void on(ChatEvents.ConversationMuted e) {
        if (e.isMuted()) {
            outbox.deleteForConversation(e.accountId(), e.conversationId(), Long.MAX_VALUE);
        }
    }
}
