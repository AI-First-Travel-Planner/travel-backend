package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.application.CommunityFollowService.FollowResult;

/** {@code PUT}, {@code DELETE /community/profiles/{accountId}/follow} ({@code community-api.md} §2.2). */
public record FollowResponse(boolean isFollowing, Integer followerCount) {

    public static FollowResponse from(FollowResult r) {
        return new FollowResponse(r.isFollowing(), r.followerCount());
    }
}
