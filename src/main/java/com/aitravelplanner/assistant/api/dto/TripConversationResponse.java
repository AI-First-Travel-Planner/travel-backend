package com.aitravelplanner.assistant.api.dto;

import com.aitravelplanner.assistant.application.AssistantService.TripConversation;
import com.aitravelplanner.trip.api.dto.DestinationPhotoResponse;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** {@code TripConversation} ({@code assistant-api.md} §3.9); mọi field có mặt kể cả khi {@code null}. */
public record TripConversationResponse(UUID tripId, UUID conversationId, List<String> destinationNames,
                                       LocalDate startDate, LocalDate endDate, DestinationPhotoResponse photo,
                                       LastMessage lastMessage, Instant lastMessageAt) {

    /** @param text đã cắt ngắn; {@code null} khi đang chờ hoặc lỗi */
    public record LastMessage(String role, String status, String text) {
    }

    public static TripConversationResponse from(TripConversation c) {
        return new TripConversationResponse(c.trip().id(), c.conversationId(),
                c.trip().destinations().stream().map(s -> s.name()).toList(), c.trip().startDate(), c.trip().endDate(),
                c.photo() == null ? null : DestinationPhotoResponse.thumbnail(c.photo()),
                new LastMessage(c.lastRole(), c.lastStatus(), c.lastText()), c.lastMessageAt());
    }
}
