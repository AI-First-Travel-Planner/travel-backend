package com.aitravelplanner.community.application;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.persistence.CommunityBlockRepository;
import com.aitravelplanner.community.persistence.CommunityFollowRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Chặn hai chiều (FR-BE-49, TASK-048). Ghi trong giao dịch có {@link PairLock} của cặp, cùng khoá với theo dõi, nên
 * chặn và theo dõi đồng thời không để lại dòng theo dõi (NFR-BE-18). Không báo người bị chặn. Log chỉ id.
 */
@Service
public class CommunityBlockService {

    private final CommunityBlockRepository blocks;
    private final CommunityFollowRepository follows;
    private final CommunityAccess access;
    private final AccountService accounts;
    private final PairLock pairLock;
    private final TransactionTemplate tx;

    public CommunityBlockService(CommunityBlockRepository blocks, CommunityFollowRepository follows,
                                 CommunityAccess access, AccountService accounts, PairLock pairLock,
                                 TransactionTemplate tx) {
        this.blocks = blocks;
        this.follows = follows;
        this.access = access;
        this.accounts = accounts;
        this.pairLock = pairLock;
        this.tx = tx;
    }

    public void block(AccountRef caller, UUID target) {
        check(caller, target);
        try {
            tx.executeWithoutResult(s -> {
                pairLock.lock(caller.id(), target);
                blocks.insert(caller.id(), target, Instant.now().truncatedTo(ChronoUnit.MILLIS));
                follows.deleteBothWays(caller.id(), target);
            });
        } catch (DataIntegrityViolationException accountDeletedMeanwhile) {
            throw new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND);
        }
    }

    public void unblock(AccountRef caller, UUID target) {
        check(caller, target);
        tx.executeWithoutResult(s -> {
            pairLock.lock(caller.id(), target);
            blocks.delete(caller.id(), target);
        });
    }

    public Page list(AccountRef caller, int limit, int offset) {
        return tx.execute(s -> {
            List<UUID> ids = blocks.blockedBy(caller.id(), limit, offset);
            List<ProfileSummary> items = List.copyOf(access.summaries(ids, caller.id()).values());
            return new Page(items, limit, offset, blocks.countBlockedBy(caller.id()));
        });
    }

    private void check(AccountRef caller, UUID target) {
        if (caller.id().equals(target)) {
            throw new ApiException(ErrorCode.COMMUNITY_BLOCK_SELF);
        }
        if (!accounts.exists(target)) {
            throw new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND);
        }
    }

    public record Page(List<ProfileSummary> items, int limit, int offset, long total) {
    }
}
