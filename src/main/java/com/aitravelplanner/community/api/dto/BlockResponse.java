package com.aitravelplanner.community.api.dto;

/** {@code PUT}, {@code DELETE /community/blocks/{accountId}} ({@code community-api.md} §2.3). */
public record BlockResponse(boolean isBlocked) {
}
