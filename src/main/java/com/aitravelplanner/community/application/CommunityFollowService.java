package com.aitravelplanner.community.application;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.domain.CommunityProfile;
import com.aitravelplanner.community.domain.ProfileVisibility;
import com.aitravelplanner.community.persistence.CommunityBlockRepository;
import com.aitravelplanner.community.persistence.CommunityFollowRepository;
import com.aitravelplanner.community.persistence.CommunityProfileRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Theo dõi một chiều (FR-BE-48, TASK-047). Ghi trong giao dịch có {@link PairLock} của cặp. Log chỉ id. */
@Service
public class CommunityFollowService {

    private final CommunityFollowRepository follows;
    private final CommunityProfileRepository profiles;
    private final CommunityBlockRepository blocks;
    private final AccountService accounts;
    private final PairLock pairLock;
    private final TransactionTemplate tx;

    public CommunityFollowService(CommunityFollowRepository follows, CommunityProfileRepository profiles,
                                  CommunityBlockRepository blocks, AccountService accounts, PairLock pairLock,
                                  TransactionTemplate tx) {
        this.follows = follows;
        this.profiles = profiles;
        this.blocks = blocks;
        this.accounts = accounts;
        this.pairLock = pairLock;
        this.tx = tx;
    }

    public FollowResult follow(AccountRef caller, UUID target) {
        check(caller, target);
        try {
            return tx.execute(s -> {
                pairLock.lock(caller.id(), target);
                // Kiểm chặn sau khi giữ khoá cặp: giao dịch chặn cùng cặp chạy trước hoặc sau trọn vẹn (TASK-048).
                if (blocks.exists(caller.id(), target)) {
                    throw new ApiException(ErrorCode.COMMUNITY_BLOCKED);
                }
                if (blocks.exists(target, caller.id())) {
                    throw new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND);
                }
                follows.insert(caller.id(), target, Instant.now().truncatedTo(ChronoUnit.MILLIS));
                return result(true, target);
            });
        } catch (DataIntegrityViolationException accountDeletedMeanwhile) {
            // Người kia xoá tài khoản giữa lúc kiểm và lúc ghi: khoá ngoại chặn, coi như không có.
            throw new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND);
        }
    }

    public FollowResult unfollow(AccountRef caller, UUID target) {
        check(caller, target);
        return tx.execute(s -> {
            pairLock.lock(caller.id(), target);
            // Người kia chặn mình ⇒ như không có (community-api §2), không lộ số người theo dõi.
            if (blocks.exists(target, caller.id())) {
                throw new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND);
            }
            follows.delete(caller.id(), target);
            return result(false, target);
        });
    }

    private void check(AccountRef caller, UUID target) {
        if (caller.id().equals(target)) {
            throw new ApiException(ErrorCode.COMMUNITY_FOLLOW_SELF);
        }
        if (!accounts.exists(target)) {
            throw new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND);
        }
    }

    /** Hồ sơ người kia {@code private} ⇒ không lộ số người theo dõi. */
    private FollowResult result(boolean following, UUID target) {
        boolean isPublic = profiles.find(target).map(CommunityProfile::visibility)
                .orElse(ProfileVisibility.PRIVATE) == ProfileVisibility.PUBLIC;
        return new FollowResult(following, isPublic ? follows.followerCount(target) : null);
    }

    public record FollowResult(boolean isFollowing, Integer followerCount) {
    }
}
