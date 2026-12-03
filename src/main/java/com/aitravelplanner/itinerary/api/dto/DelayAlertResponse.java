package com.aitravelplanner.itinerary.api.dto;

import java.util.List;
import java.util.UUID;

/**
 * API-31. {@code delayRisk}: HIGH (đã quá giờ bắt đầu, chưa tới nơi) · NONE (không có gì để trễ / đang ở đúng chỗ)
 * · UNKNOWN (chưa có dữ liệu tuyến). {@code estimatedDelayMinutes} chỉ có khi HIGH.
 */
public record DelayAlertResponse(UUID itineraryId, String delayRisk, Integer estimatedDelayMinutes,
                                 List<String> suggestedActions) {}
