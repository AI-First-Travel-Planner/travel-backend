package com.aitravelplanner.community.domain;

import java.util.UUID;

/** {@code ProfileSummary} ({@code community-api.md} §3.2): tác giả, người trong danh sách. */
public record ProfileSummary(UUID accountId, String displayName, String username, boolean isFollowing) {
}
