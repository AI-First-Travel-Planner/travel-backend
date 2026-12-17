package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.persistence.HiddenPostRepository;
import com.aitravelplanner.community.persistence.SharedTripRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Ẩn một bài khỏi bảng tin của mình và hoàn tác (FR-BE-53, TASK-055). Chỉ ảnh hưởng người gọi. Log chỉ id. */
@Service
public class HiddenPostService {

    private final HiddenPostRepository hidden;
    private final SharedTripRepository sharedTrips;
    private final TransactionTemplate tx;

    public HiddenPostService(HiddenPostRepository hidden, SharedTripRepository sharedTrips, TransactionTemplate tx) {
        this.hidden = hidden;
        this.sharedTrips = sharedTrips;
        this.tx = tx;
    }

    /**
     * Bài phải xem được theo quyền chung ({@link SharedTripAccess}); không, hoặc id sai dạng ⇒
     * {@code COMMUNITY_POST_NOT_FOUND} (như {@code GET /shared-trips/{id}}).
     */
    public void hide(AccountRef caller, String rawPostId) {
        UUID postId = parse(rawPostId);
        if (postId == null) {
            throw new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND);
        }
        try {
            tx.executeWithoutResult(s -> {
                if (sharedTrips.findVisible(postId, caller.id()).isEmpty()) {
                    throw new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND);
                }
                hidden.insert(caller.id(), postId, Instant.now().truncatedTo(ChronoUnit.MILLIS));
            });
        } catch (DataIntegrityViolationException postRemovedMeanwhile) {
            throw new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND);
        }
    }

    /** Hoàn tác: xoá nếu có, không kiểm bài (chỉ đụng dữ liệu của người gọi); id sai dạng thì không có gì để xoá. */
    public void unhide(AccountRef caller, String rawPostId) {
        UUID postId = parse(rawPostId);
        if (postId != null) {
            tx.executeWithoutResult(s -> hidden.delete(caller.id(), postId));
        }
    }

    private static UUID parse(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }
}
