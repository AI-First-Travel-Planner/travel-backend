package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.community.application.SharedTripMapper.SharedTrip;
import com.aitravelplanner.community.domain.CheckIn;
import com.aitravelplanner.community.domain.FeedTab;
import com.aitravelplanner.community.persistence.CommunityFeedRepository;
import com.aitravelplanner.community.persistence.CommunityFeedRepository.Entry;
import com.aitravelplanner.community.persistence.SharedTripRepository.Page;
import com.aitravelplanner.trip.application.TripDirectory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Bảng tin Khám phá (FR-BE-53, TASK-056, TASK-188): chuyến được chia sẻ và bài check-in; tab {@code for_you}
 * bài {@code public} của mọi người, {@code following} bài của người mình theo dõi (bỏ bài của mình); bỏ bài đã ẩn, người đã ẩn, chặn hai chiều. Thứ tự lần
 * đổi chia sẻ gần nhất (CQ-CM-02 tạm). Dựng theo lô. Log chỉ id.
 */
@Service
public class CommunityFeedService {

    private final CommunityFeedRepository feed;
    private final TripDirectory trips;
    private final SharedTripQueryService sharedTrips;
    private final CheckInQueryService checkIns;
    private final TransactionTemplate tx;

    public CommunityFeedService(CommunityFeedRepository feed, TripDirectory trips, SharedTripQueryService sharedTrips,
                                CheckInQueryService checkIns, TransactionTemplate tx) {
        this.feed = feed;
        this.trips = trips;
        this.sharedTrips = sharedTrips;
        this.checkIns = checkIns;
        this.tx = tx;
    }

    /** {@code tab} thiếu hoặc sai, {@code destinationId} sai dạng ⇒ {@code 422 COMMON_VALIDATION_FAILED}. */
    public Result list(AccountRef viewer, String rawTab, String rawDestinationId, int limit, int offset) {
        List<FieldErrorItem> errors = new ArrayList<>();
        Optional<FeedTab> tab = FeedTab.parse(rawTab);
        if (tab.isEmpty()) {
            errors.add(fieldError("tab"));
        }
        UUID destinationId = null;
        if (rawDestinationId != null) {
            try {
                destinationId = UUID.fromString(rawDestinationId);
            } catch (IllegalArgumentException malformed) {
                errors.add(fieldError("destinationId"));
            }
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        UUID destination = destinationId;
        Set<UUID> tripIds = destinationId == null ? null : trips.tripIdsWithDestination(destinationId);
        return tx.execute(s -> {
            Page<Entry> page = feed.pageOfAllKinds(viewer.id(), tab.get(), destination, tripIds, limit, offset);
            return new Result(assemble(page.items(), viewer.id()), limit, offset, page.total());
        });
    }

    /** Mỗi loại dựng một lô, giữ thứ tự chung; dòng không dựng được thì bỏ. */
    private List<Item> assemble(List<Entry> entries, UUID viewer) {
        Map<UUID, SharedTrip> tripById = new HashMap<>();
        sharedTrips.assembleList(entries.stream().map(Entry::sharedTrip).filter(Objects::nonNull).toList(), viewer)
                .forEach(t -> tripById.put(t.id(), t));
        Map<UUID, CheckIn> checkInById = new HashMap<>();
        checkIns.assemble(entries.stream().map(Entry::checkIn).filter(Objects::nonNull).toList(), viewer)
                .forEach(c -> checkInById.put(c.id(), c));
        return entries.stream().map(e -> e.sharedTrip() != null
                        ? new Item(tripById.get(e.sharedTrip().id()), null)
                        : new Item(null, checkInById.get(e.checkIn().id())))
                .filter(i -> i.sharedTrip() != null || i.checkIn() != null).toList();
    }

    private static FieldErrorItem fieldError(String field) {
        return new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(),
                ErrorCode.COMMON_VALIDATION_FAILED.messageVi());
    }

    /** {@code FeedItem} (§3.8): đúng một trong hai khác {@code null}. */
    public record Item(SharedTrip sharedTrip, CheckIn checkIn) {
    }

    public record Result(List<Item> items, int limit, int offset, long total) {
    }
}
