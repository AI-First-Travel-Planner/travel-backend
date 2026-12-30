package com.aitravelplanner.chat.api.dto;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Body của {@code chat-api.md} v0.1. Nhận nguyên nút JSON để mọi giá trị sai, kể cả sai kiểu, ra {@code 422} đúng trường.
 */
public final class ChatRequests {

    private ChatRequests() {
    }

    public record OpenDirect(JsonNode accountId) {
    }

    public record Send(JsonNode clientMessageId, JsonNode text, JsonNode mediaId, JsonNode placeId, JsonNode postId,
                       JsonNode replyToMessageId) {

        /** Chữ của tin không vào nhật ký. */
        @Override
        public String toString() {
            return "Send[]";
        }
    }

    public record Share(JsonNode placeId, JsonNode postId, JsonNode accountIds, JsonNode text) {

        @Override
        public String toString() {
            return "Share[]";
        }
    }

    public record Read(JsonNode upToSeq) {
    }

    public record Mute(JsonNode isMuted) {
    }
}
