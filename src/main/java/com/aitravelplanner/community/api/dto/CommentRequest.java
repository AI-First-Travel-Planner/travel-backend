package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.common.api.json.StrictString;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

/** Body {@code POST /community/posts/{postId}/comments} ({@code community-api.md} §2.8). Sai kiểu JSON ⇒ {@code 400}. */
public record CommentRequest(
        @JsonDeserialize(using = StrictString.class) String content,
        @JsonDeserialize(using = StrictString.class) String replyToCommentId) {
}
