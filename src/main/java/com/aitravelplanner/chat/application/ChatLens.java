package com.aitravelplanner.chat.application;

import com.aitravelplanner.chat.persistence.ChatMessageRepository.Row;

import java.util.Set;
import java.util.UUID;

/**
 * Cách một người thấy tin của một cuộc ({@code chat-api.md} v0.3 §1.5): tin tới {@code after} coi như không có, tin của
 * người trong {@code hidden} bị che nội dung. Cuộc hai người không che gì.
 */
record ChatLens(UUID viewer, long after, Set<UUID> hidden) {

    static ChatLens direct(UUID viewer) {
        return new ChatLens(viewer, 0, Set.of());
    }

    boolean hides(Row r) {
        return r.senderId() != null && hidden.contains(r.senderId());
    }

    boolean sees(Row r) {
        return r.seq() > after;
    }
}
