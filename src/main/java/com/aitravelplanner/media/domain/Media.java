package com.aitravelplanner.media.domain;

import java.time.Instant;
import java.util.UUID;

/** Một dòng {@code media} ({@code V36}). {@code storePublicId} tách khỏi {@code id} (ADR-E11 mục 5). */
public record Media(UUID id, UUID accountId, MediaKind kind, MediaStatus status, ModerationStatus moderation,
                    RejectionReason rejectionReason, FailureReason failureReason, String contentType, long sizeBytes,
                    Integer width, Integer height, String storePublicId, Instant uploadExpiresAt, Instant createdAt,
                    Instant processingAt, Instant readyAt) {
}
