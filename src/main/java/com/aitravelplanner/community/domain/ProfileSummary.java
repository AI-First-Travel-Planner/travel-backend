package com.aitravelplanner.community.domain;

import com.aitravelplanner.media.domain.MediaRef;

import java.util.UUID;

/**
 * {@code ProfileSummary} ({@code community-api.md} v0.2 §3.2): tác giả, người trong danh sách. {@code avatar}
 * {@code null} ⇒ chưa có ảnh, hoặc một bên đã chặn bên kia (TASK-177).
 */
public record ProfileSummary(UUID accountId, String displayName, String username, MediaRef avatar,
                             boolean isFollowing) {
}
