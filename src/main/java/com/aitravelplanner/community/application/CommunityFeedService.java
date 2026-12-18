package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.community.application.SharedTripMapper.SharedTrip;
import com.aitravelplanner.community.domain.FeedTab;
import com.aitravelplanner.community.persistence.CommunityFeedRepository;
import com.aitravelplanner.community.persistence.SharedTripRepository.Page;
import com.aitravelplanner.community.persistence.SharedTripRepository.Row;
import com.aitravelplanner.trip.application.TripDirectory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Bảng tin Khám phá (FR-BE-53, TASK-056): tab {@code for_you} mọi chuyến {@code public}, {@code following} chuyến
 * {@code public} của người mình theo dõi (bỏ chuyến của mình); bỏ bài đã ẩn, người đã ẩn, chặn hai chiều. Thứ tự lần
 * đổi chia sẻ gần nhất (CQ-CM-02 tạm). Dựng theo lô. Log chỉ id.
 */
@Service
public class CommunityFeedService {

    private final CommunityFeedRepository feed;
    private final TripDirectory trips;
    private final SharedTripQueryService assembler;
    private final TransactionTemplate tx;

    public CommunityFeedService(CommunityFeedRepository feed, TripDirectory trips, SharedTripQueryService assembler,
                                TransactionTemplate tx) {
        this.feed = feed;
        this.trips = trips;
        this.assembler = assembler;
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
        Set<UUID> tripIds = destinationId == null ? null : trips.tripIdsWithDestination(destinationId);
        return tx.execute(s -> {
            Page<Row> page = feed.page(viewer.id(), tab.get(), tripIds, limit, offset);
            return new Result(assembler.assembleList(page.items(), viewer.id()), limit, offset, page.total());
        });
    }

    private static FieldErrorItem fieldError(String field) {
        return new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(),
                ErrorCode.COMMON_VALIDATION_FAILED.messageVi());
    }

    public record Result(List<SharedTrip> items, int limit, int offset, long total) {
    }
}
