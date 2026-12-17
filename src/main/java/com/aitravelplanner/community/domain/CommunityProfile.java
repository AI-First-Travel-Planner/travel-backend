package com.aitravelplanner.community.domain;

import java.util.UUID;

/** Một dòng {@code community_profile}. Chưa có dòng ⇒ {@link #empty(UUID)}. */
public record CommunityProfile(UUID accountId, String displayName, String username, String bio,
                               ProfileVisibility visibility) {

    public static CommunityProfile empty(UUID accountId) {
        return new CommunityProfile(accountId, null, null, null, ProfileVisibility.PRIVATE);
    }
}
