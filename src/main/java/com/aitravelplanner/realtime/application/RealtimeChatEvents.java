package com.aitravelplanner.realtime.application;

import com.aitravelplanner.chat.application.ChatEvents;
import com.aitravelplanner.chat.application.ChatService;
import com.aitravelplanner.chat.domain.ChatMessage;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Chuyển sự kiện nhắn riêng thành khung ({@code realtime-api.md} v0.1 §3), chỉ sau khi commit. Ở đây chỉ xếp hàng; tin
 * được dựng riêng cho từng người nhận ngay trước khi gửi, theo quyền lúc đó.
 */
@Component
public class RealtimeChatEvents {

    static final String CREATED = "chat.message.created";
    static final String UPDATED = "chat.message.updated";
    static final String CHANGED = "chat.conversation.changed";

    private final RealtimeSessions sessions;
    private final ChatService chat;

    public RealtimeChatEvents(RealtimeSessions sessions, ChatService chat) {
        this.sessions = sessions;
        this.chat = chat;
    }

    private record MessageData(UUID conversationId, ChatMessage message) {
    }

    private record ChangedData(UUID conversationId, String reason) {
    }

    @TransactionalEventListener
    public void on(ChatEvents.MessageCreated e) {
        message(CREATED, e.conversationId(), e.messageId(), List.of(e.senderId(), e.recipientId()));
    }

    @TransactionalEventListener
    public void on(ChatEvents.MessageUpdated e) {
        message(UPDATED, e.conversationId(), e.messageId(), e.memberIds());
    }

    @TransactionalEventListener
    public void on(ChatEvents.ConversationRead e) {
        changed(e.conversationId(), e.accountId(), "read");
    }

    @TransactionalEventListener
    public void on(ChatEvents.ConversationMuted e) {
        changed(e.conversationId(), e.accountId(), "muted");
    }

    private void message(String type, UUID conversationId, UUID messageId, Collection<UUID> accounts) {
        for (UUID account : accounts) {
            send(type, account, viewer -> chat.messageFor(conversationId, messageId, viewer)
                    .map(m -> new MessageData(conversationId, m)));
        }
    }

    private void changed(UUID conversationId, UUID account, String reason) {
        send(CHANGED, account, viewer -> chat.canView(conversationId, viewer)
                ? Optional.of(new ChangedData(conversationId, reason)) : Optional.empty());
    }

    private void send(String type, UUID account, Function<UUID, Optional<Object>> data) {
        sessions.of(account).forEach(c -> c.chat(type, () -> data.apply(account)));
    }
}
