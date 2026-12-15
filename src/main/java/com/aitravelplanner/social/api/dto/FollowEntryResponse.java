package com.aitravelplanner.social.api.dto;

import java.time.LocalDateTime;
import java.util.UUID;

/** Một dòng trong danh sách người theo dõi / đang theo dõi. Tên/ảnh {@code null} khi chưa có hồ sơ công khai. */
public record FollowEntryResponse(UUID accountId, String displayName, String avatarUrl, LocalDateTime followedAt) {
}
