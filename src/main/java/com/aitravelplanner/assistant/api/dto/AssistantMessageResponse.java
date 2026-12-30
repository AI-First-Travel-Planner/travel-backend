package com.aitravelplanner.assistant.api.dto;

import com.aitravelplanner.assistant.application.AssistantService.MessageView;
import com.aitravelplanner.assistant.persistence.AssistantRepository.Message;
import com.aitravelplanner.place.api.dto.PlaceResponse;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** {@code AssistantMessage} ({@code assistant-api.md} §3.1); mọi field có mặt kể cả khi {@code null}. */
public record AssistantMessageResponse(UUID id, UUID conversationId, String role, String status,
                                       String unsupportedReason, String text, List<Suggestion> placeSuggestions,
                                       JsonNode proposal, TripDraftResponse tripDraft, Instant createdAt, Instant completedAt) {

    public record Suggestion(PlaceResponse place, String destinationName, String reason) {
    }

    public static AssistantMessageResponse from(MessageView v) {
        Message m = v.message();
        return new AssistantMessageResponse(m.id(), m.conversationId(), m.role(), m.status(), m.unsupportedReason(),
                m.content(), v.suggestions().stream().map(s -> new Suggestion(PlaceResponse.from(s.place()),
                        s.destinationName(), s.reason())).toList(), v.proposal(), TripDraftResponse.from(v.tripDraft()), m.createdAt(), m.completedAt());
    }
}
