package com.aitravelplanner.social.api.dto;

import java.time.LocalDateTime;
import java.util.UUID;

/** Một dòng của API-20. {@code score}/{@code modelName} null = gợi ý tính bằng code, chưa có mô hình. */
public record RecommendationLogSummaryResponse(
        UUID id,
        UUID tripId,
        String recommendationType,
        Double score,
        String modelName,
        Long latencyMs,
        LocalDateTime createdAt
) {}
