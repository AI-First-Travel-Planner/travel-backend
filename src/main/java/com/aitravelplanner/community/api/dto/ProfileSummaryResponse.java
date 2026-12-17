package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.domain.ProfileSummary;

import java.util.UUID;

/** {@code ProfileSummary} ({@code community-api.md} §3.2). */
public record ProfileSummaryResponse(UUID accountId, String displayName, String username, boolean isFollowing) {

    public static ProfileSummaryResponse from(ProfileSummary s) {
        return new ProfileSummaryResponse(s.accountId(), s.displayName(), s.username(), s.isFollowing());
    }
}
