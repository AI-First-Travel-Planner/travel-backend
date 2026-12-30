package com.aitravelplanner.chat.api.dto;

/** Kết quả ngắn của {@code chat-api.md} v0.1 §2.7 → §2.9. */
public final class ChatResponses {

    private ChatResponses() {
    }

    public record Heart(int heartCount, boolean isHeartedByMe) {
    }

    public record Read(int unreadCount) {
    }

    public record Mute(boolean isMuted) {
    }
}
