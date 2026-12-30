package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.domain.CheckIn;
import com.aitravelplanner.community.persistence.CheckInRepository;
import com.aitravelplanner.community.persistence.SavedCheckInRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Lưu, bỏ lưu bài check-in ({@code community-api.md} v0.3 §2.10, TASK-188 FR-T188-4). */
@Service
public class SavedCheckInService {

    private static final String FOREIGN_KEY_VIOLATION = "23503";

    private final CheckInRepository checkIns;
    private final CheckInQueryService queries;
    private final SavedCheckInRepository saved;
    private final TransactionTemplate tx;
    private final Clock clock;

    public SavedCheckInService(CheckInRepository checkIns, CheckInQueryService queries, SavedCheckInRepository saved,
                               TransactionTemplate tx, Clock clock) {
        this.checkIns = checkIns;
        this.queries = queries;
        this.saved = saved;
        this.tx = tx;
        this.clock = clock;
    }

    /** Không xem được ⇒ {@code 404}; bài của mình ⇒ {@code 422}; lưu lặp lại giữ {@code savedAt}. */
    public Saved save(AccountRef viewer, String rawPostId) {
        UUID id = parse(rawPostId);
        try {
            return tx.execute(s -> {
                if (visible(id, viewer.id()).ownerId().equals(viewer.id())) {
                    throw new ApiException(ErrorCode.COMMUNITY_SAVE_OWN_POST);
                }
                Instant savedAt = saved.save(viewer.id(), id, clock.instant().truncatedTo(ChronoUnit.MILLIS));
                return new Saved(queries.view(viewer, id), savedAt);
            });
        } catch (DataIntegrityViolationException e) {
            if (!(e.getMostSpecificCause() instanceof SQLException sql)
                    || !FOREIGN_KEY_VIOLATION.equals(sql.getSQLState())) {
                throw e;
            }
            // Bài bị xoá giữa lúc kiểm và lúc ghi.
            throw new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND);
        }
    }

    /** Cùng kiểm quyền như lưu; mất quyền ⇒ {@code 404}, dòng lưu giữ nguyên. */
    public void unsave(AccountRef viewer, String rawPostId) {
        UUID id = parse(rawPostId);
        tx.executeWithoutResult(s -> {
            visible(id, viewer.id());
            saved.delete(viewer.id(), id);
        });
    }

    private CheckInRepository.Row visible(UUID id, UUID viewer) {
        return checkIns.findVisible(id, viewer)
                .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND));
    }

    private static UUID parse(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND);
        }
    }

    public record Saved(CheckIn checkIn, Instant savedAt) {
    }
}
