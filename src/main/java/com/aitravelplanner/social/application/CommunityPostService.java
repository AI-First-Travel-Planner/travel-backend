package com.aitravelplanner.social.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.social.persistence.CommunityPostEntity;
import com.aitravelplanner.social.persistence.CommunityPostRepository;
import com.aitravelplanner.social.persistence.PostCommentRepository;
import com.aitravelplanner.social.persistence.PostLikeRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Bài viết cộng đồng ({@code community_post}) kèm số like/bình luận thật. */
@Service
public class CommunityPostService {

    private final CommunityPostRepository postRepository;
    private final PostLikeRepository likeRepository;
    private final PostCommentRepository commentRepository;
    private final SocialAccessPolicy accessPolicy;
    private final ObjectMapper objectMapper;

    public CommunityPostService(CommunityPostRepository postRepository, PostLikeRepository likeRepository,
                                PostCommentRepository commentRepository, SocialAccessPolicy accessPolicy,
                                ObjectMapper objectMapper) {
        this.postRepository = postRepository;
        this.likeRepository = likeRepository;
        this.commentRepository = commentRepository;
        this.accessPolicy = accessPolicy;
        this.objectMapper = objectMapper;
    }

    public record PostStats(long likeCount, long commentCount, boolean liked) {
    }

    /**
     * Đăng bài; kèm {@code itineraryId} ⇒ chia sẻ lịch đó, và chỉ chủ chuyến mới được chia sẻ (người khác nhận
     * {@code ITINERARY_NOT_FOUND}). Bài này <b>không</b> đổi trạng thái của chuyến đi hay lịch trình: bảng {@code trip}
     * không có cờ công khai ({@code data-model.md} §6 #11) — "công khai" của lịch trình chỉ nghĩa là có bài công khai
     * chia sẻ nó ({@link #isSharedPublicly}).
     */
    @Transactional
    public CommunityPostEntity create(UUID accountId, String title, String content, List<String> mediaUrls,
                                      Boolean isPublic, UUID itineraryId) {
        requireValidContent(title, content, mediaUrls);
        boolean publicPost = isPublic == null || isPublic;
        if (itineraryId != null) {
            accessPolicy.requireOwnedItinerary(itineraryId, accountId);
        }
        LocalDateTime now = LocalDateTime.now();
        return postRepository.save(CommunityPostEntity.builder()
                .id(UuidV7.next())
                .accountId(accountId)
                .title(title.trim())
                .content(content)
                .mediaUrls(writeMedia(mediaUrls))
                .isPublic(publicPost)
                .itineraryId(itineraryId)
                .createdAt(now)
                .updatedAt(now)
                .build());
    }

    /** Chi tiết một bài; bài riêng tư chỉ chủ bài xem được (người khác nhận 404). */
    @Transactional(readOnly = true)
    public CommunityPostEntity get(UUID postId, UUID viewerId) {
        return accessPolicy.requireVisiblePost(postId, viewerId);
    }

    /**
     * Sửa bài (chỉ chủ bài). {@code isPublic = null} ⇒ giữ nguyên; {@code mediaUrls = null} ⇒ xoá hết ảnh.
     * Lịch trình đính kèm không đổi được.
     */
    @Transactional
    public CommunityPostEntity update(UUID postId, UUID actorId, String title, String content,
                                      List<String> mediaUrls, Boolean isPublic) {
        requireValidContent(title, content, mediaUrls);
        CommunityPostEntity post = accessPolicy.requireOwnedPost(postId, actorId);
        post.setTitle(title.trim());
        post.setContent(content);
        post.setMediaUrls(writeMedia(mediaUrls));
        if (isPublic != null) {
            post.setPublic(isPublic);
        }
        post.setUpdatedAt(LocalDateTime.now());
        return postRepository.save(post);
    }

    /** Xoá bài (chỉ chủ bài); lượt thích và bình luận xoá theo khoá ngoại {@code ON DELETE CASCADE}. */
    @Transactional
    public void delete(UUID postId, UUID actorId) {
        postRepository.delete(accessPolicy.requireOwnedPost(postId, actorId));
    }

    /** News Feed: bài công khai, mới nhất trước. */
    @Transactional(readOnly = true)
    public Page<CommunityPostEntity> listPublic(int page, int size) {
        return postRepository.findPublicFeed(PageRequest.of(page, size));
    }

    /** Duyệt lịch trình cộng đồng: chỉ bài công khai có gắn lịch trình. */
    @Transactional(readOnly = true)
    public Page<CommunityPostEntity> listSharedItineraries(int page, int size) {
        return postRepository.findPublicSharedItineraries(PageRequest.of(page, size));
    }

    /** Bài của chính {@code accountId}, kể cả riêng tư. */
    @Transactional(readOnly = true)
    public Page<CommunityPostEntity> listByAuthor(UUID accountId, int page, int size) {
        return postRepository.findByAuthor(accountId, PageRequest.of(page, size));
    }

    /** Lịch trình có nằm trong một bài cộng đồng công khai không (API-32). */
    @Transactional(readOnly = true)
    public boolean isSharedPublicly(UUID itineraryId) {
        return postRepository.existsByItineraryIdAndIsPublic(itineraryId, true);
    }

    @Transactional(readOnly = true)
    public PostStats statsOf(UUID postId, UUID viewerAccountId) {
        return new PostStats(likeRepository.countByPostId(postId), commentRepository.countByPostId(postId),
                viewerAccountId != null && likeRepository.existsByPostIdAndAccountId(postId, viewerAccountId));
    }

    /** Thống kê cho cả trang bằng 3 truy vấn cố định (không N+1); bài không có số liệu ⇒ 0/0/false. */
    @Transactional(readOnly = true)
    public Map<UUID, PostStats> statsOf(Collection<UUID> postIds, UUID viewerAccountId) {
        if (postIds == null || postIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Long> likes = new HashMap<>();
        likeRepository.countByPostIds(postIds).forEach(c -> likes.put(c.getPostId(), c.getTotal()));
        Map<UUID, Long> comments = new HashMap<>();
        commentRepository.countByPostIds(postIds).forEach(c -> comments.put(c.getPostId(), c.getTotal()));
        Set<UUID> liked = viewerAccountId == null
                ? Set.of() : new HashSet<>(likeRepository.findLikedPostIds(viewerAccountId, postIds));
        Map<UUID, PostStats> result = new HashMap<>();
        for (UUID id : postIds) {
            result.put(id, new PostStats(likes.getOrDefault(id, 0L), comments.getOrDefault(id, 0L),
                    liked.contains(id)));
        }
        return result;
    }

    public List<String> mediaUrlsOf(CommunityPostEntity post) {
        if (post.getMediaUrls() == null) {
            return List.of();
        }
        try {
            return objectMapper.readValue(post.getMediaUrls(), new TypeReference<List<String>>() { });
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private static void requireValidContent(String title, String content, List<String> mediaUrls) {
        if (title == null || title.isBlank() || title.trim().length() > 500
                || content == null || content.isBlank() || content.length() > 10000) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
        }
        if (mediaUrls != null) {
            if (mediaUrls.size() > 10) {
                throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
            }
            for (String url : mediaUrls) {
                if (url == null || url.isBlank() || url.length() > 1024) {
                    throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
                }
            }
        }
    }

    private String writeMedia(List<String> mediaUrls) {
        try {
            return objectMapper.writeValueAsString(mediaUrls == null ? List.of() : mediaUrls);
        } catch (JsonProcessingException e) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
        }
    }
}
