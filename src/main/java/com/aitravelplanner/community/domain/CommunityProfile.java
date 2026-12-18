package com.aitravelplanner.community.domain;

import java.util.UUID;

/**
 * Một dòng {@code community_profile}. Chưa có dòng ⇒ {@link #empty(UUID)}. {@code displayName} là tên của tài khoản
 * (TASK-067), service ghép bằng {@link #withDisplayName(String)}; bảng không còn là nguồn.
 */
public record CommunityProfile(UUID accountId, String displayName, String username, String bio,
                               ProfileVisibility visibility) {

    public static CommunityProfile empty(UUID accountId) {
        return new CommunityProfile(accountId, null, null, null, ProfileVisibility.PRIVATE);
    }

    public CommunityProfile withDisplayName(String name) {
        return new CommunityProfile(accountId, name, username, bio, visibility);
    }
}
