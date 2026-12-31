package com.aitravelplanner.chat.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Sự kiện nội bộ của trò chuyện, phát trong giao dịch ghi (CR-026, TASK-202). Chỉ phát khi có đổi thật: gửi lại cùng
 * {@code clientMessageId}, thu hồi lần hai, bấm tim như cũ thì không phát. Chỉ mang id và số thứ tự, không mang chữ.
 */
public final class ChatEvents {

    private ChatEvents() {
    }

    /**
     * @param tripId       chuyến của nhóm; {@code null} ⇒ cuộc hai người
     * @param recipientIds người được báo có tin
     * @param coveredIds   người trong nhóm chặn nhau với người gửi: chỉ thấy tin bị che, không được báo
     */
    public record MessageCreated(UUID conversationId, UUID messageId, long seq, UUID senderId, UUID tripId,
                                 List<UUID> recipientIds, List<UUID> coveredIds, Instant at) {

        /** Tin của cuộc hai người. */
        public MessageCreated(UUID conversationId, UUID messageId, long seq, UUID senderId, UUID recipientId,
                              Instant at) {
            this(conversationId, messageId, seq, senderId, null, List.of(recipientId), List.of(), at);
        }
    }

    /** {@code accountId} vừa có nhóm của chuyến trong danh sách cuộc (TASK-214). */
    public record GroupJoined(UUID conversationId, UUID accountId) {
    }

    /** {@code accountId} vừa mất nhóm của chuyến. */
    public record GroupLeft(UUID conversationId, UUID accountId) {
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
