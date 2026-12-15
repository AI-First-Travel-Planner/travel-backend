package com.aitravelplanner.social.api.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * {@code itineraryId}: lịch trình được chia sẻ (null = bài thường).
 * {@code authorName}: hiện luôn null — chưa có nguồn tên hiển thị công khai (journal 2026-11-15-remove-user-profile).
 */
public record CommunityPostResponse(UUID id, String title, String content, String authorName, List<String> mediaUrls,
                                    Boolean isPublic, UUID itineraryId, LocalDateTime createdAt, Long likeCount,
                                    Long commentCount, Boolean liked) {}
