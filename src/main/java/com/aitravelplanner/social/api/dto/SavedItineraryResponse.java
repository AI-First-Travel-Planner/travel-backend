package com.aitravelplanner.social.api.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record SavedItineraryResponse(
        UUID id,
        UUID itineraryId,
        LocalDateTime savedAt) {
}
