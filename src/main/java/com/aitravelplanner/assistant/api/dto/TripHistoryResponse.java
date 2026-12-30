package com.aitravelplanner.assistant.api.dto;

import com.aitravelplanner.assistant.application.AssistantService.TripHistory;

import java.util.List;
import java.util.UUID;

/** Tin của cuộc La Cà theo chuyến ({@code assistant-api.md} §2.5), cũ trước. */
public record TripHistoryResponse(UUID conversationId, String greeting, List<AssistantMessageResponse> messages,
                                  boolean hasMore) {

    public static TripHistoryResponse from(TripHistory h) {
        return new TripHistoryResponse(h.conversationId(), h.greeting(),
                h.messages().stream().map(AssistantMessageResponse::from).toList(), h.hasMore());
    }
}
