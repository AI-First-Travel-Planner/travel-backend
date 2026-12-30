package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.media.domain.MediaRef;

import java.util.UUID;

/** {@code ProfileSummary} ({@code community-api.md} §3.2). */
public record ProfileSummaryResponse(UUID accountId, String displayName, String username, MediaRef avatar,
                                     boolean isFollowing) {

    public static ProfileSummaryResponse from(ProfileSummary s) {
        return new ProfileSummaryResponse(s.accountId(), s.displayName(), s.username(), s.avatar(), s.isFollowing());
    }
}
