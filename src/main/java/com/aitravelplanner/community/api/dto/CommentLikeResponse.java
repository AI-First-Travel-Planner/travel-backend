package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.application.PostCommentService.LikeResult;

/** {@code PUT} · {@code DELETE …/comments/{commentId}/like} ({@code community-api.md} §2.8). */
public record CommentLikeResponse(boolean isLiked, int likeCount) {

    public static CommentLikeResponse from(LikeResult r) {
        return new CommentLikeResponse(r.isLiked(), r.likeCount());
    }
}
