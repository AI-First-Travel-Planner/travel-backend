package com.aitravelplanner.community.api.dto;

/** {@code PUT}, {@code DELETE /community/hidden-authors/{accountId}} ({@code community-api.md} §2.3). */
public record HiddenResponse(boolean isHidden) {
}
