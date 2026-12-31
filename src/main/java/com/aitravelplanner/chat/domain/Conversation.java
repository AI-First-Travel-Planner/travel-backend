package com.aitravelplanner.chat.domain;

import com.aitravelplanner.trip.api.dto.DestinationPhotoResponse;
import com.aitravelplanner.community.domain.ProfileSummary;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** {@code Conversation} ({@code chat-api.md} v0.3 §3.1) như một người trong cuộc thấy. */
public record Conversation(UUID id, String kind, UUID tripId, String title, List<ProfileSummary> participants,
                           DestinationPhotoResponse coverPhoto,
                           LastMessage lastMessage, int unreadCount, boolean isMuted, boolean canSend,
                           long latestSyncSeq, Instant createdAt) {

    public static final String KIND_DIRECT = "direct";
    public static final String KIND_TRIP_GROUP = "trip_group";

    public record LastMessage(UUID id, long seq, String kind, String preview, UUID senderId, boolean isMine,
                              Instant createdAt, boolean recalled) {

        @Override
        public String toString() {
            return "LastMessage[id=" + id + "]";
        }
    }

    @Override
    public String toString() {
        return "Conversation[id=" + id + "]";
    }
}
