package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.domain.CommunityEvents;
import com.aitravelplanner.community.persistence.PostLikeRepository;
import com.aitravelplanner.community.persistence.PostRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Thích, bỏ thích bài ({@code community-api.md} v0.1.2 §2.8, TASK-059). */
@Service
public class PostLikeService {

    private static final String FOREIGN_KEY_VIOLATION = "23503";

    private final VisiblePosts posts;
    private final PostLikeRepository likes;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;

    public PostLikeService(VisiblePosts posts, PostLikeRepository likes, TransactionTemplate tx,
                           ApplicationEventPublisher events) {
        this.events = events;
        this.posts = posts;
        this.likes = likes;
        this.tx = tx;
    }

    /**
     * {@code like = true} thích, {@code false} bỏ thích (FR-T059-1, 2); tự idempotent. Bài không có, sai dạng id hoặc
     * người gọi không xem được ⇒ {@code 404 COMMUNITY_POST_NOT_FOUND}.
     */
    public LikeResult setLiked(AccountRef viewer, String rawPostId, boolean like) {
        UUID postId = parse(rawPostId);
        try {
            return tx.execute(s -> {
                PostRepository.Ref post = posts.find(postId, viewer.id())
                        .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND));
                if (like) {
                    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
                    if (likes.like(postId, post.kind(), viewer.id(), now) > 0) {
                        events.publishEvent(new CommunityEvents.PostLiked(postId, post.kind(), post.ownerId(),
                                viewer.id(), now));
                    }
                } else {
                    likes.unlike(postId, viewer.id());
                }
                return new LikeResult(like, likes.count(postId));
            });
        } catch (DataIntegrityViolationException e) {
            if (!(e.getMostSpecificCause() instanceof SQLException sql)
                    || !FOREIGN_KEY_VIOLATION.equals(sql.getSQLState())) {
                throw e;
            }
            // Bài bị bỏ chia sẻ hoặc bị xoá giữa lúc kiểm và lúc ghi.
            throw new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND);
        }
    }

    private static UUID parse(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND);
        }
    }

    public record LikeResult(boolean isLiked, int likeCount) {
    }
}
