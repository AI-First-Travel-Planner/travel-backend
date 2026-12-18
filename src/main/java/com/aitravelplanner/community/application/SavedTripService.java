package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.application.SharedTripMapper.SharedTrip;
import com.aitravelplanner.community.persistence.SavedTripRepository;
import com.aitravelplanner.community.persistence.SharedTripRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Lưu, bỏ lưu chuyến được chia sẻ ({@code community-api.md} v0.1.2 §2.10, TASK-062). */
@Service
public class SavedTripService {

    private static final String FOREIGN_KEY_VIOLATION = "23503";

    private final SharedTripRepository shares;
    private final SharedTripQueryService sharedTrips;
    private final SavedTripRepository saved;
    private final TransactionTemplate tx;

    public SavedTripService(SharedTripRepository shares, SharedTripQueryService sharedTrips,
                            SavedTripRepository saved, TransactionTemplate tx) {
        this.shares = shares;
        this.sharedTrips = sharedTrips;
        this.saved = saved;
        this.tx = tx;
    }

    /**
     * FR-T062-1: xem được (không ⇒ {@code 404}), không phải chuyến của mình ({@code 422}); lưu lặp lại giữ
     * {@code savedAt}. Trả {@code SavedItem} kèm bài sau khi lưu.
     */
    public Saved save(AccountRef viewer, String rawSharedTripId) {
        UUID id = parse(rawSharedTripId);
        try {
            return tx.execute(s -> {
                SharedTripRepository.Row row = shares.findVisible(id, viewer.id())
                        .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_SHARED_TRIP_NOT_FOUND));
                if (row.ownerId().equals(viewer.id())) {
                    throw new ApiException(ErrorCode.COMMUNITY_SAVE_OWN_TRIP);
                }
                Instant savedAt = saved.save(viewer.id(), id, Instant.now().truncatedTo(ChronoUnit.MILLIS));
                return new Saved(sharedTrips.view(viewer, id.toString()), savedAt);
            });
        } catch (DataIntegrityViolationException e) {
            if (!(e.getMostSpecificCause() instanceof SQLException sql)
                    || !FOREIGN_KEY_VIOLATION.equals(sql.getSQLState())) {
                throw e;
            }
            // Bỏ chia sẻ giữa lúc kiểm và lúc ghi.
            throw new ApiException(ErrorCode.COMMUNITY_SHARED_TRIP_NOT_FOUND);
        }
    }

    /** FR-T062-2: cùng kiểm quyền như lưu; mất quyền ⇒ {@code 404}, dòng lưu giữ nguyên (§6). */
    public void unsave(AccountRef viewer, String rawSharedTripId) {
        UUID id = parse(rawSharedTripId);
        tx.executeWithoutResult(s -> {
            if (shares.findVisible(id, viewer.id()).isEmpty()) {
                throw new ApiException(ErrorCode.COMMUNITY_SHARED_TRIP_NOT_FOUND);
            }
            saved.delete(viewer.id(), id);
        });
    }

    private static UUID parse(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(ErrorCode.COMMUNITY_SHARED_TRIP_NOT_FOUND);
        }
    }

    public record Saved(SharedTrip sharedTrip, Instant savedAt) {
    }
}
