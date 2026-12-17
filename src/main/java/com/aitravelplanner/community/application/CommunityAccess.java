package com.aitravelplanner.community.application;

import com.aitravelplanner.community.domain.CommunityProfile;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.persistence.CommunityFollowRepository;
import com.aitravelplanner.community.persistence.CommunityProfileRepository;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Truy vấn dùng chung cho mọi phiếu của chain CH-046-community: dựng {@link ProfileSummary} theo lô. {@code isFollowing}
 * theo người xem (TASK-047); TASK-048, 049, 055 thêm lọc chặn, ẩn. Gọi trong giao dịch đang mở.
 */
@Component
public class CommunityAccess {

    private final CommunityProfileRepository profiles;
    private final CommunityFollowRepository follows;

    public CommunityAccess(CommunityProfileRepository profiles, CommunityFollowRepository follows) {
        this.profiles = profiles;
        this.follows = follows;
    }

    /** {@code ProfileSummary} cho từng id, giữ thứ tự vào; chưa có hồ sơ ⇒ tên {@code null}. */
    public Map<UUID, ProfileSummary> summaries(Collection<UUID> accountIds, UUID viewer) {
        Map<UUID, CommunityProfile> rows = profiles.findAll(accountIds).stream()
                .collect(Collectors.toMap(CommunityProfile::accountId, Function.identity()));
        Set<UUID> following = follows.followedBy(viewer, accountIds);
        Map<UUID, ProfileSummary> out = new LinkedHashMap<>();
        for (UUID id : accountIds) {
            CommunityProfile p = rows.get(id);
            out.put(id, new ProfileSummary(id, p == null ? null : p.displayName(), p == null ? null : p.username(),
                    following.contains(id)));
        }
        return out;
    }
}
