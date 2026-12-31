package com.aitravelplanner.chat.domain;

import com.aitravelplanner.community.domain.PostCard;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.media.domain.MediaRef;

import java.time.Instant;
import java.util.UUID;

/**
 * {@code ChatMessage} ({@code chat-api.md} v0.3 §3.2) như một người đọc cụ thể thấy. {@code hiddenByBlock}: tin trong nhóm
 * của người đã chặn nhau với người đọc, nội dung rỗng.
 */
public record ChatMessage(UUID id, UUID conversationId, UUID clientMessageId, long seq, long syncSeq, String kind,
                          ProfileSummary sender, boolean isMine, String text, MediaRef image,
                          boolean imageUnavailable, PlaceRef place, PostCard post, boolean postUnavailable,
                          ReplyRef replyTo, int heartCount, boolean isHeartedByMe, boolean recalled,
                          boolean hiddenByBlock, Instant createdAt) {

    public record PlaceRef(UUID placeId, String name, String type, String address, UUID destinationId,
                           String destinationName) {
    }

    public record ReplyRef(UUID messageId, long seq, String preview, UUID senderId, boolean isMine,
                           boolean recalled) {

        @Override
        public String toString() {
            return "ReplyRef[messageId=" + messageId + "]";
        }
    }

    /** Chỉ id: nội dung tin không vào nhật ký. */
    @Override
    public String toString() {
        return "ChatMessage[id=" + id + "]";
    }
}
