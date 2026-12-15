package com.aitravelplanner.social.api.dto;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
/** {@code authorName}: hiện luôn null — chưa có nguồn tên hiển thị công khai (journal 2026-11-15-remove-user-profile). */
public record ReviewResponse(UUID id, UUID placeId, BigDecimal rating, String content, String authorName,
                             LocalDateTime createdAt) {}
