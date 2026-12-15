package com.aitravelplanner.social.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record PostCommentRequest(
        @NotBlank @Size(max = 2000) String content,
        UUID parentCommentId) {
}
