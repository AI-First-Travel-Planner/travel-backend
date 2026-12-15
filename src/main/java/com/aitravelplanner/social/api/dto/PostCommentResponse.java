package com.aitravelplanner.social.api.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record PostCommentResponse(
        UUID id,
        UUID postId,
        UUID accountId,
        String authorName,
        UUID parentCommentId,
        String content,
        LocalDateTime createdAt) {
}
