package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.application.CommunityProfileService.MyProfile;
import com.aitravelplanner.community.domain.CommunityProfile;

import java.util.UUID;

/** {@code Profile} ({@code community-api.md} §3.1). Mọi khoá luôn có mặt, kể cả khi {@code null}. */
public record ProfileResponse(UUID accountId, String displayName, String username, String bio,
                              String profileVisibility, Integer followerCount, Integer followingCount,
                              Integer likeCount, boolean isMe, boolean isFollowing, boolean isFollowedBy,
                              boolean isBlocked, boolean isAuthorHidden) {

    public static ProfileResponse mine(MyProfile mine) {
        CommunityProfile p = mine.profile();
        return new ProfileResponse(p.accountId(), p.displayName(), p.username(), p.bio(), p.visibility().value(),
                mine.followerCount(), mine.followingCount(), mine.likeCount(), true, false, false, false, false);
    }
}
