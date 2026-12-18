package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.community.application.SharedTripMapper.SharedTrip;
import com.aitravelplanner.community.domain.FeedTab;
import com.aitravelplanner.community.persistence.CommunityFeedRepository;
import com.aitravelplanner.community.persistence.SharedTripRepository.Page;
import com.aitravelplanner.community.persistence.SharedTripRepository.Row;
import com.aitravelplanner.itinerary.application.ItineraryPlaceUsage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * "Có trong lịch trình của ai" ({@code community-api.md} v0.1.2 §2.11, TASK-065 FR-T065-4): chuyến {@code public} có
 * hoạt động ở nơi trong lịch hiện tại, cùng bộ lọc bảng tin {@code for_you} (chặn hai chiều, bài đã ẩn, người đã ẩn;
 * chuyến của mình chỉ khi {@code public}), thứ tự {@code content_updated_at DESC}.
 */
@Service
public class PlaceSharedTripService {

    private final PlaceReviewQueryService placeCheck;
    private final ItineraryPlaceUsage usage;
    private final CommunityFeedRepository feed;
    private final SharedTripQueryService assembler;
    private final TransactionTemplate tx;

    public PlaceSharedTripService(PlaceReviewQueryService placeCheck, ItineraryPlaceUsage usage,
                                  CommunityFeedRepository feed, SharedTripQueryService assembler,
                                  TransactionTemplate tx) {
        this.placeCheck = placeCheck;
        this.usage = usage;
        this.feed = feed;
        this.assembler = assembler;
        this.tx = tx;
    }

    public Result list(AccountRef viewer, String rawPlaceId, int limit, int offset) {
        UUID placeId = placeCheck.activePlace(rawPlaceId);
        Set<UUID> tripIds = usage.tripIdsWithPlace(placeId);
        return tx.execute(s -> {
            Page<Row> page = feed.page(viewer.id(), FeedTab.FOR_YOU, tripIds, limit, offset);
            return new Result(assembler.assembleList(page.items(), viewer.id()), limit, offset, page.total());
        });
    }

    public record Result(List<SharedTrip> items, int limit, int offset, long total) {
    }
}
