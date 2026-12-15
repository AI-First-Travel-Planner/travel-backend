package com.aitravelplanner.social.api.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record SocialProfileResponse(
        UUID accountId,
        String displayName,
        String avatarUrl,
        String bio,
        long followerCount,
        long followingCount,
        boolean following,
        LocalDateTime updatedAt) {
}
