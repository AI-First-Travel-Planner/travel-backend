package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.community.application.PostCommentService.Comment;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** {@code Comment} ({@code community-api.md} §3.6). */
public record CommentResponse(UUID id, UUID postId, UUID parentCommentId, ProfileSummaryResponse author,
                              String content, int likeCount, boolean isLiked, boolean canDelete,
                              List<CommentResponse> replies, Instant createdAt) {

    public static CommentResponse from(Comment c) {
        return new CommentResponse(c.id(), c.postId(), c.parentCommentId(), ProfileSummaryResponse.from(c.author()),
                c.content(), c.likeCount(), c.isLiked(), c.canDelete(),
                c.replies() == null ? null : c.replies().stream().map(CommentResponse::from).toList(),
                c.createdAt());
    }

    /** {@code DELETE …/comments/{commentId}}. */
    public record Deleted(Instant deletedAt) {
    }
}
