package com.aitravelplanner.social.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import com.aitravelplanner.social.persistence.CommunityPostEntity;
import com.aitravelplanner.social.persistence.CommunityPostRepository;
import com.aitravelplanner.trip.application.TripService;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Quy tắc truy cập dùng chung cho mọi thao tác trên bài viết và lịch trình của module Social, để không lặp logic
 * phân quyền ở từng service (chống Broken Object Level Authorization).
 *
 * <p>Quyết định nghiệp vụ (đặc tả GĐ3 chưa có hợp đồng Social — {@code data-model.md} §5, Q-08; áp dụng nguyên tắc
 * an toàn mặc định):
 * <ul>
 *   <li>Bài công khai ({@code is_public = true}): mọi tài khoản đã đăng ký xem và tương tác được.</li>
 *   <li>Bài riêng tư: chỉ chủ bài. Người khác nhận {@code 404 COMMON_NOT_FOUND} — giống bài không tồn tại, không lộ sự
 *       tồn tại của tài nguyên riêng tư.</li>
 *   <li>Sửa/xoá: chỉ chủ. Người xem được nhưng không phải chủ ⇒ {@code 403 UNAUTHORIZED}.</li>
 *   <li>Lịch trình: chủ chuyến đi, hoặc lịch trình đang được chia sẻ trong một bài công khai. Còn lại
 *       {@code 404 ITINERARY_NOT_FOUND}.</li>
 * </ul>
 */
@Component
public class SocialAccessPolicy {

    private final CommunityPostRepository postRepository;
    private final ItineraryRepository itineraryRepository;
    private final TripService tripService;

    public SocialAccessPolicy(CommunityPostRepository postRepository, ItineraryRepository itineraryRepository,
                              TripService tripService) {
        this.postRepository = postRepository;
        this.itineraryRepository = itineraryRepository;
        this.tripService = tripService;
    }

    /** Bài này {@code viewerId} có được xem/tương tác không. */
    public boolean canView(CommunityPostEntity post, UUID viewerId) {
        return post.isPublic() || post.getAccountId().equals(viewerId);
    }

    /**
     * Bài tồn tại và {@code viewerId} được truy cập.
     *
     * @throws ApiException {@code COMMON_NOT_FOUND} khi bài không có hoặc là bài riêng tư của người khác
     */
    public CommunityPostEntity requireVisiblePost(UUID postId, UUID viewerId) {
        CommunityPostEntity post = postRepository.findById(postId)
                .orElseThrow(() -> new ApiException(ErrorCode.COMMON_NOT_FOUND));
        if (!canView(post, viewerId)) {
            throw new ApiException(ErrorCode.COMMON_NOT_FOUND);
        }
        return post;
    }

    /**
     * Bài tồn tại, xem được và do {@code actorId} sở hữu.
     *
     * @throws ApiException {@code COMMON_NOT_FOUND} khi không xem được; {@code UNAUTHORIZED} khi xem được nhưng không
     *                      phải chủ bài
     */
    public CommunityPostEntity requireOwnedPost(UUID postId, UUID actorId) {
        CommunityPostEntity post = requireVisiblePost(postId, actorId);
        if (!post.getAccountId().equals(actorId)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED);
        }
        return post;
    }

    /** Lịch trình thuộc chuyến đi của {@code accountId}. */
    public boolean ownsItinerary(ItineraryEntity itinerary, UUID accountId) {
        try {
            tripService.get(new AccountRef(accountId), itinerary.getTripId().toString());
            return true;
        } catch (ApiException e) {
            return false;
        }
    }

    /**
     * Lịch trình tồn tại và thuộc quyền của chính {@code accountId} (dùng khi chia sẻ).
     *
     * @throws ApiException {@code ITINERARY_NOT_FOUND} khi không có hoặc của người khác
     */
    public ItineraryEntity requireOwnedItinerary(UUID itineraryId, UUID accountId) {
        ItineraryEntity itinerary = itineraryRepository.findById(itineraryId)
                .orElseThrow(() -> new ApiException(ErrorCode.ITINERARY_NOT_FOUND));
        if (!ownsItinerary(itinerary, accountId)) {
            throw new ApiException(ErrorCode.ITINERARY_NOT_FOUND);
        }
        return itinerary;
    }

    /**
     * Lịch trình mà {@code accountId} được lưu: của chính mình, hoặc đang chia sẻ trong bài công khai.
     *
     * @throws ApiException {@code ITINERARY_NOT_FOUND} khi không có hoặc riêng tư của người khác
     */
    public ItineraryEntity requireAccessibleItinerary(UUID itineraryId, UUID accountId) {
        ItineraryEntity itinerary = itineraryRepository.findById(itineraryId)
                .orElseThrow(() -> new ApiException(ErrorCode.ITINERARY_NOT_FOUND));
        if (postRepository.existsByItineraryIdAndIsPublic(itineraryId, true) || ownsItinerary(itinerary, accountId)) {
            return itinerary;
        }
        throw new ApiException(ErrorCode.ITINERARY_NOT_FOUND);
    }
}
