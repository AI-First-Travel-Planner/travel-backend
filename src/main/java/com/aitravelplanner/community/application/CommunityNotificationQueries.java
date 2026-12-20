package com.aitravelplanner.community.application;

import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.persistence.SharedTripRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Truy vấn cộng đồng mà module {@code notification} cần (TASK-068): chặn, quyền xem bài, {@code ProfileSummary}. Module
 * thông báo không đọc bảng cộng đồng trực tiếp (rule 03 luật 4).
 */
@Component
public class CommunityNotificationQueries {

    private final CommunityAccess access;
    private final SharedTripRepository shares;
    private final TransactionTemplate tx;

    public CommunityNotificationQueries(CommunityAccess access, SharedTripRepository shares, TransactionTemplate tx) {
        this.access = access;
        this.shares = shares;
        this.tx = tx;
    }

    /** {@code a} chặn {@code b} hoặc ngược lại (R-12.1). */
    public boolean isBlockedEitherWay(UUID a, UUID b) {
        return Boolean.TRUE.equals(tx.execute(s -> access.isBlockedEitherWay(a, b)));
    }

    /** Mọi người {@code viewer} chặn hoặc đã chặn {@code viewer}. */
    public Set<UUID> blockedEitherWay(UUID viewer) {
        return tx.execute(s -> access.blockedEitherWay(viewer));
    }

    /** {@code viewer} xem được bài {@code postId} ({@code community-api.md} §2). */
    public boolean canViewPost(UUID postId, UUID viewer) {
        return Boolean.TRUE.equals(tx.execute(s -> shares.findVisible(postId, viewer).isPresent()));
    }

    /** Bài trong {@code postIds} mà {@code viewer} xem được. */
    public Set<UUID> visiblePosts(Collection<UUID> postIds, UUID viewer) {
        return tx.execute(s -> {
            Set<UUID> out = new LinkedHashSet<>();
            for (UUID id : postIds) {
                if (shares.findVisible(id, viewer).isPresent()) {
                    out.add(id);
                }
            }
            return out;
        });
    }

    /** {@code ProfileSummary} theo lô, {@code isFollowing} theo {@code viewer}; không lọc chặn. */
    public Map<UUID, ProfileSummary> summaries(Collection<UUID> accountIds, UUID viewer) {
        return tx.execute(s -> access.summaries(accountIds, viewer));
    }
}
