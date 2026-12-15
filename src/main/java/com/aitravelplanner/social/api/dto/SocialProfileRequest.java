package com.aitravelplanner.social.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SocialProfileRequest(
        @NotBlank @Size(max = 120) String displayName,
        @Size(max = 1024) String avatarUrl,
        @Size(max = 500) String bio) {
}
