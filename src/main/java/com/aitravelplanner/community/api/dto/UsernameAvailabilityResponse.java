package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.application.CommunityProfileService.Availability;

/** {@code GET /community/usernames/{username}/availability} ({@code community-api.md} §2.1). */
public record UsernameAvailabilityResponse(String username, boolean isAvailable) {

    public static UsernameAvailabilityResponse from(Availability a) {
        return new UsernameAvailabilityResponse(a.username(), a.isAvailable());
    }
}
