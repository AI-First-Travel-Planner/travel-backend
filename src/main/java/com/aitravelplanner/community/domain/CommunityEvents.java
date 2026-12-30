package com.aitravelplanner.community.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * Sự kiện cộng đồng cho module khác nghe (TASK-068, {@code notification-api.md} §1.1). Phát trong giao dịch ghi; người
 * nghe xử lý sau khi giao dịch commit. Chỉ mang id, không mang nội dung.
 */
public final class CommunityEvents {

    private CommunityEvents() {
    }

    /** {@code follower} bắt đầu theo dõi {@code followee} (chỉ khi thêm dòng mới). */
    public record FollowCreated(UUID followerId, UUID followeeId, Instant at) {
    }

    /** {@code likerId} thích bài {@code postId} của {@code ownerId} (chỉ khi thêm dòng mới). */
    public record PostLiked(UUID postId, PostKind kind, UUID ownerId, UUID likerId, Instant at) {
    }

    /**
     * Bình luận mới {@code commentId} trên bài {@code postId} của {@code ownerId}. {@code repliedToAuthorId}: tác giả
     * bình luận được trả lời; {@code null} với bình luận gốc.
     */
    public record CommentCreated(UUID postId, PostKind kind, UUID ownerId, UUID commentId, UUID authorId,
                                 UUID repliedToAuthorId, Instant at) {
    }
}
