package com.aitravelplanner.social.api.dto;
import java.math.BigDecimal;
import java.util.UUID;
/** Lấy từ bảng {@code place}, sắp theo điểm đánh giá. {@code estimatedPrice} VND/người, null = chưa biết. */
public record PlaceRecommendationResponse(UUID id, String name, String type, BigDecimal rating, String address,
                                          BigDecimal latitude, BigDecimal longitude, Long estimatedPrice,
                                          Integer avgVisitMinutes, String openingHours, String providerUrl) {}
