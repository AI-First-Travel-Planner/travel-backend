package com.aitravelplanner.social.api.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.UUID;

/** {@code itineraryId}: lịch trình được chia sẻ trong bài (tuỳ chọn). Ngoài contract v3.0. */
public record CommunityPostRequest(@NotBlank String title, @NotBlank String content, List<String> mediaUrls,
                                   Boolean isPublic, UUID itineraryId) {}
