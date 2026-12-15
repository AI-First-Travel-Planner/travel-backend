package com.aitravelplanner.social.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.social.persistence.CommunityPostRepository;
import com.aitravelplanner.social.persistence.PostCommentEntity;
import com.aitravelplanner.social.persistence.PostCommentRepository;
import com.aitravelplanner.social.persistence.PostLikeRepository;
import com.aitravelplanner.social.persistence.SavedItineraryEntity;
import com.aitravelplanner.social.persistence.SavedItineraryRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Likes, comments, and saved itineraries for the social module. Mọi thao tác trên bài đều qua
 * {@link SocialAccessPolicy} — bài riêng tư chỉ chủ bài truy cập được.
 */
@Service
public class PostInteractionService {

    private final PostLikeRepository likeRepository;
    private final PostCommentRepository commentRepository;
    private final CommunityPostRepository postRepository;
    private final SavedItineraryRepository savedItineraryRepository;
    private final SocialAccessPolicy accessPolicy;

    public PostInteractionService(PostLikeRepository likeRepository,
                                  PostCommentRepository commentRepository,
                                  CommunityPostRepository postRepository,
                                  SavedItineraryRepository savedItineraryRepository,
                                  SocialAccessPolicy accessPolicy) {
        this.likeRepository = likeRepository;
        this.commentRepository = commentRepository;
        this.postRepository = postRepository;
        this.savedItineraryRepository = savedItineraryRepository;
        this.accessPolicy = accessPolicy;
    }

    public record LikeState(UUID postId, long likeCount, boolean liked) {
    }

    public record SaveState(UUID itineraryId, boolean saved) {
    }

    /** Thích bài (idempotent). Bài riêng tư của người khác ⇒ 404, không ghi gì. */
    @Transactional
    public LikeState like(UUID postId, UUID accountId) {
        accessPolicy.requireVisiblePost(postId, accountId);
        likeRepository.insertIfAbsent(UuidV7.next(), postId, accountId, LocalDateTime.now());
        return new LikeState(postId, likeRepository.countByPostId(postId), true);
    }

    /** Bỏ thích (idempotent). Cùng quy tắc truy cập với {@link #like}. */
    @Transactional
    public LikeState unlike(UUID postId, UUID accountId) {
        accessPolicy.requireVisiblePost(postId, accountId);
        likeRepository.deleteByPostIdAndAccountId(postId, accountId);
        return new LikeState(postId, likeRepository.countByPostId(postId), false);
    }

    @Transactional
    public PostCommentEntity addComment(UUID postId, UUID accountId, UUID parentCommentId, String content) {
        accessPolicy.requireVisiblePost(postId, accountId);
        requireContent(content);
        if (parentCommentId != null) {
            PostCommentEntity parent = commentRepository.findById(parentCommentId)
                    .orElseThrow(() -> new ApiException(ErrorCode.COMMON_NOT_FOUND));
            // Kiểm tra quyền xem bài chứa bình luận cha trước để tránh lộ tồn tại bình luận thuộc bài riêng tư.
            accessPolicy.requireVisiblePost(parent.getPostId(), accountId);
            if (!parent.getPostId().equals(postId)) {
                throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
            }
        }
        LocalDateTime now = LocalDateTime.now();
        return commentRepository.save(PostCommentEntity.builder()
                .id(UuidV7.next())
                .postId(postId)
                .accountId(accountId)
                .parentCommentId(parentCommentId)
                .content(content.trim())
                .createdAt(now)
                .updatedAt(now)
                .build());
    }

    /** Bình luận của bài, mới nhất trước. Người không xem được bài ⇒ 404. */
    @Transactional(readOnly = true)
    public Page<PostCommentEntity> listComments(UUID postId, UUID viewerId, int page, int size) {
        accessPolicy.requireVisiblePost(postId, viewerId);
        return commentRepository.findByPost(postId, PageRequest.of(page, size));
    }

    /** Sửa nội dung bình luận của chính mình trên bài mình còn xem được. */
    @Transactional
    public PostCommentEntity editComment(UUID postId, UUID commentId, UUID accountId, String content) {
        accessPolicy.requireVisiblePost(postId, accountId);
        requireContent(content);
        PostCommentEntity comment = commentOf(postId, commentId);
        if (!comment.getAccountId().equals(accountId)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED);
        }
        comment.setContent(content.trim());
        comment.setUpdatedAt(LocalDateTime.now());
        return commentRepository.save(comment);
    }

    /**
     * Xoá bình luận của chính mình. Kiểm tra quyền truy cập bài trước (bài riêng tư của người khác ⇒ 404);
     * bài xem được nhưng không phải tác giả bình luận ⇒ 403.
     */
    @Transactional
    public void deleteComment(UUID postId, UUID commentId, UUID accountId) {
        accessPolicy.requireVisiblePost(postId, accountId);
        PostCommentEntity comment = commentOf(postId, commentId);
        if (!comment.getAccountId().equals(accountId)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED);
        }
        commentRepository.delete(comment);
    }

    /**
     * Lưu lịch trình (idempotent). Chỉ lưu được lịch trình của chính mình hoặc lịch trình đang chia sẻ trong bài công
     * khai; còn lại ⇒ {@code ITINERARY_NOT_FOUND}.
     */
    @Transactional
    public SaveState saveItinerary(UUID itineraryId, UUID accountId) {
        accessPolicy.requireAccessibleItinerary(itineraryId, accountId);
        savedItineraryRepository.insertIfAbsent(UuidV7.next(), accountId, itineraryId, LocalDateTime.now());
        return new SaveState(itineraryId, true);
    }

    @Transactional
    public SaveState unsaveItinerary(UUID itineraryId, UUID accountId) {
        savedItineraryRepository.deleteSaved(accountId, itineraryId);
        return new SaveState(itineraryId, false);
    }

    @Transactional(readOnly = true)
    public Page<SavedItineraryEntity> listSavedItineraries(UUID accountId, int page, int size) {
        return savedItineraryRepository.findByAccount(accountId, PageRequest.of(page, size));
    }

    private PostCommentEntity commentOf(UUID postId, UUID commentId) {
        if (!postRepository.existsById(postId)) {
            throw new ApiException(ErrorCode.COMMON_NOT_FOUND);
        }
        PostCommentEntity comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new ApiException(ErrorCode.COMMON_NOT_FOUND));
        if (!comment.getPostId().equals(postId)) {
            throw new ApiException(ErrorCode.COMMON_NOT_FOUND);
        }
        return comment;
    }

    private static void requireContent(String content) {
        if (content == null || content.isBlank() || content.trim().length() > 2000) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
        }
    }
}
