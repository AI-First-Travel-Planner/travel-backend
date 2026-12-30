package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.persistence.PostRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/** Mở một bài theo id, cả hai loại ({@code GET /community/posts/{postId}}, TASK-188): thông báo chỉ có {@code postId}. */
@Service
public class PostReadService {

    private final VisiblePosts posts;
    private final SharedTripQueryService sharedTrips;
    private final CheckInQueryService checkIns;
    private final TransactionTemplate tx;

    public PostReadService(VisiblePosts posts, SharedTripQueryService sharedTrips, CheckInQueryService checkIns,
                           TransactionTemplate tx) {
        this.posts = posts;
        this.sharedTrips = sharedTrips;
        this.checkIns = checkIns;
        this.tx = tx;
    }

    public CommunityFeedService.Item open(AccountRef viewer, String rawPostId) {
        UUID id = parse(rawPostId);
        try {
            return tx.execute(s -> {
                PostRepository.Ref post = posts.find(id, viewer.id())
                        .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND));
                return switch (post.kind()) {
                    case SHARED_TRIP -> new CommunityFeedService.Item(sharedTrips.view(viewer, id.toString()), null);
                    case CHECK_IN -> new CommunityFeedService.Item(null, checkIns.view(viewer, id));
                };
            });
        } catch (ApiException e) {
            // Chuyến bị bỏ chia sẻ giữa hai lần đọc: ở đường này vẫn là "không có bài".
            throw e.code() == ErrorCode.COMMUNITY_SHARED_TRIP_NOT_FOUND
                    ? new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND) : e;
        }
    }

    private static UUID parse(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND);
        }
    }
}
