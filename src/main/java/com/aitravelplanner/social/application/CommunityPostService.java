package com.aitravelplanner.social.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import com.aitravelplanner.social.persistence.CommunityPostEntity;
import com.aitravelplanner.social.persistence.CommunityPostRepository;
import com.aitravelplanner.social.persistence.PostCommentRepository;
import com.aitravelplanner.social.persistence.PostLikeRepository;
import com.aitravelplanner.trip.application.TripService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Bài viết cộng đồng ({@code community_post}) kèm số like/bình luận thật. */
@Service
public class CommunityPostService {

    private final CommunityPostRepository postRepository;
    private final PostLikeRepository likeRepository;
    private final PostCommentRepository commentRepository;
    private final ItineraryRepository itineraryRepository;
    private final TripService tripService;
    private final ObjectMapper objectMapper;

    public CommunityPostService(CommunityPostRepository postRepository, PostLikeRepository likeRepository,
                                PostCommentRepository commentRepository, ItineraryRepository itineraryRepository,
                                TripService tripService, ObjectMapper objectMapper) {
        this.postRepository = postRepository;
        this.likeRepository = likeRepository;
        this.commentRepository = commentRepository;
        this.itineraryRepository = itineraryRepository;
        this.tripService = tripService;
        this.objectMapper = objectMapper;
    }

    public record PostStats(long likeCount, long commentCount, boolean liked) {
    }

    /**
     * Đăng bài; kèm {@code itineraryId} ⇒ chia sẻ lịch đó (phải xem được lịch). Bài công khai chia sẻ lịch ⇒ chỉ chủ
     * chuyến được đăng và chuyến được bật công khai, để API-15/32 dùng lại được (journal 2026-11-04-api-20-34).
     */
    @Transactional
    public CommunityPostEntity create(UUID accountId, String title, String content, List<String> mediaUrls,
                                      Boolean isPublic, UUID itineraryId) {
        boolean publicPost = isPublic == null || isPublic;
        if (itineraryId != null) {
            ItineraryEntity itinerary = itineraryRepository.findById(itineraryId)
                    .orElseThrow(() -> new ApiException(ErrorCode.ITINERARY_NOT_FOUND));
            try {
                tripService.get(new AccountRef(accountId), itinerary.getTripId().toString());
            } catch (ApiException e) {
                throw new ApiException(ErrorCode.ITINERARY_NOT_FOUND);
            }
        }
        LocalDateTime now = LocalDateTime.now();
        try {
            return postRepository.save(CommunityPostEntity.builder()
                    .id(UuidV7.next())
                    .accountId(accountId)
                    .title(title.trim())
                    .content(content)
                    .mediaUrls(objectMapper.writeValueAsString(mediaUrls == null ? List.of() : mediaUrls))
                    .isPublic(publicPost)
                    .itineraryId(itineraryId)
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    @Transactional(readOnly = true)
    public Page<CommunityPostEntity> listPublic(int page, int size) {
        return postRepository.findByIsPublicOrderByCreatedAtDesc(true, PageRequest.of(page, size));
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
}
