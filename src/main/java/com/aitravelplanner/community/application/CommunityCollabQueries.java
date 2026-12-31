package com.aitravelplanner.community.application;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.domain.Usernames;
import com.aitravelplanner.community.persistence.CommunityProfileRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Truy vấn cộng đồng mà module {@code collab} cần (TASK-212): tìm người để mời, chặn, {@code ProfileSummary}. Module đi
 * cùng nhau không đọc bảng cộng đồng trực tiếp (rule 03 luật 4).
 */
@Component
public class CommunityCollabQueries {

    private final CommunityAccess access;
    private final CommunityProfileRepository profiles;
    private final AccountService accounts;
    private final TransactionTemplate tx;

    public CommunityCollabQueries(CommunityAccess access, CommunityProfileRepository profiles,
                                  AccountService accounts, TransactionTemplate tx) {
        this.access = access;
        this.profiles = profiles;
        this.accounts = accounts;
        this.tx = tx;
    }

    /**
     * Người mang tên này. Tên sai định dạng ⇒ rỗng. Đúng một trong hai tham số khác {@code null}. Người gọi tự kiểm
     * chặn. Trả về thì tài khoản được giữ tới hết giao dịch đang mở.
     */
    public Optional<UUID> findPerson(UUID accountId, String username) {
        return tx.execute(s -> {
            UUID id = accountId != null ? accountId
                    : Optional.ofNullable(Usernames.normalize(username)).filter(Usernames::isValid)
                            .flatMap(profiles::ownerOf).orElse(null);
            return id == null ? Optional.<UUID>empty() : accounts.holdExisting(Set.of(id)).stream().findFirst();
        });
    }

    public boolean isBlockedEitherWay(UUID a, UUID b) {
        return Boolean.TRUE.equals(tx.execute(s -> access.isBlockedEitherWay(a, b)));
    }

    /** Mọi người {@code viewer} chặn hoặc đã chặn {@code viewer}. */
    public Set<UUID> blockedEitherWay(UUID viewer) {
        return tx.execute(s -> access.blockedEitherWay(viewer));
    }

    /** {@code ProfileSummary} theo lô, {@code isFollowing} theo {@code viewer}; không lọc chặn. */
    public Map<UUID, ProfileSummary> summaries(Collection<UUID> accountIds, UUID viewer) {
        return tx.execute(s -> access.summaries(accountIds, viewer));
    }
}
