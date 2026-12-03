package com.aitravelplanner.social.api.dto;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;
import java.util.UUID;

/** API-21. {@code request}/{@code response} đã bỏ khoá nhạy cảm (prompt, token, email, toạ độ). */
public record RecommendationLogDetailResponse(
        UUID id,
        UUID accountId,
        UUID tripId,
        String recommendationType,
        JsonNode request,
        JsonNode response,
        Double score,
        String modelName,
        Long latencyMs,
        LocalDateTime createdAt
) {}
