package com.aitravelplanner.social.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Sửa bài ({@code PUT /community/posts/{postId}}): thay toàn bộ tiêu đề, nội dung, ảnh. {@code isPublic = null} ⇒ giữ
 * nguyên; lịch trình đính kèm không đổi được. Ngoài contract v3.0.
 */
public record CommunityPostUpdateRequest(@NotBlank @Size(max = 500) String title,
                                         @NotBlank @Size(max = 10000) String content,
                                         @Size(max = 10) List<@NotBlank @Size(max = 1024) String> mediaUrls,
                                         Boolean isPublic) {}
