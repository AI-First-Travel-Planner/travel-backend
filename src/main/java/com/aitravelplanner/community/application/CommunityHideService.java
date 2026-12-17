package com.aitravelplanner.community.application;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.persistence.CommunityBlockRepository;
import com.aitravelplanner.community.persistence.CommunityHideRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Ẩn mọi bài của một người khỏi bảng tin của mình (FR-BE-49, TASK-049). Chỉ ảnh hưởng người gọi. Log chỉ id. */
@Service
public class CommunityHideService {

    private final CommunityHideRepository hides;
    private final CommunityBlockRepository blocks;
    private final AccountService accounts;
    private final TransactionTemplate tx;

    public CommunityHideService(CommunityHideRepository hides, CommunityBlockRepository blocks,
                                AccountService accounts, TransactionTemplate tx) {
        this.hides = hides;
        this.blocks = blocks;
        this.accounts = accounts;
        this.tx = tx;
    }

    /** @return trạng thái sau thao tác; tự ẩn mình không ghi gì ⇒ {@code false} (bài của mình luôn hiện với mình). */
    public boolean hide(AccountRef caller, UUID author) {
        if (caller.id().equals(author)) {
            return false;
        }
        try {
            tx.executeWithoutResult(s -> {
                if (!accounts.exists(author) || blocks.exists(author, caller.id())) {
                    throw new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND);
                }
                hides.insert(caller.id(), author, Instant.now().truncatedTo(ChronoUnit.MILLIS));
            });
            return true;
        } catch (DataIntegrityViolationException accountDeletedMeanwhile) {
            throw new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND);
        }
    }

    /** Bỏ ẩn: xoá nếu có, không kiểm người kia (chỉ đụng dữ liệu của người gọi). */
    public void show(AccountRef caller, UUID author) {
        tx.executeWithoutResult(s -> hides.delete(caller.id(), author));
    }
}
