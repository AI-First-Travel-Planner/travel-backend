package com.aitravelplanner.chat.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Sự kiện nội bộ của nhắn riêng, phát trong giao dịch ghi (CR-026, TASK-202). Chỉ phát khi có đổi thật: gửi lại cùng
 * {@code clientMessageId}, thu hồi lần hai, bấm tim như cũ thì không phát. Chỉ mang id và số thứ tự, không mang chữ.
 */
public final class ChatEvents {

    private ChatEvents() {
    }

    public record MessageCreated(UUID conversationId, UUID messageId, long seq, UUID senderId, UUID recipientId,
                                 Instant at) {
    }

    /** Thu hồi hoặc đổi tim. {@code memberIds}: người còn trong cuộc. */
    public record MessageUpdated(UUID conversationId, UUID messageId, List<UUID> memberIds) {
    }

    /** Mốc đã đọc của {@code accountId} vừa tiến tới {@code lastReadSeq}. */
    public record ConversationRead(UUID conversationId, UUID accountId, long lastReadSeq) {
    }

    public record ConversationMuted(UUID conversationId, UUID accountId, boolean isMuted) {
    }
}
