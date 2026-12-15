package com.aitravelplanner.social.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Sửa bình luận ({@code PUT .../comments/{commentId}}); cùng giới hạn độ dài với lúc tạo. */
public record PostCommentUpdateRequest(@NotBlank @Size(max = 2000) String content) {
}
