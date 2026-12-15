package com.aitravelplanner.social.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * {@code itineraryId}: lịch trình được chia sẻ trong bài (tuỳ chọn, chỉ chủ chuyến đi mới chia sẻ được).
 * Giới hạn độ dài theo CSDL ({@code title varchar(500)}) và mặc định an toàn: nội dung ≤ 10000 ký tự, tối đa 10 ảnh.
 * Ngoài contract v3.0.
 */
public record CommunityPostRequest(@NotBlank @Size(max = 500) String title,
                                   @NotBlank @Size(max = 10000) String content,
                                   @Size(max = 10) List<@NotBlank @Size(max = 1024) String> mediaUrls,
                                   Boolean isPublic, UUID itineraryId) {}
