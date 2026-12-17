package com.aitravelplanner.community.application;

import com.aitravelplanner.community.domain.CommunityProfile;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.persistence.CommunityProfileRepository;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Truy vấn dùng chung cho mọi phiếu của chain CH-046-community: dựng {@link ProfileSummary} theo lô. TASK-047 điền
 * {@code isFollowing}; TASK-048, 049, 055 thêm lọc chặn, ẩn. Gọi trong giao dịch đang mở.
 */
@Component
public class CommunityAccess {

    private final CommunityProfileRepository profiles;

    public CommunityAccess(CommunityProfileRepository profiles) {
        this.profiles = profiles;
    }

    /** {@code ProfileSummary} cho từng id, giữ thứ tự vào; chưa có hồ sơ ⇒ tên {@code null}. */
    public Map<UUID, ProfileSummary> summaries(Collection<UUID> accountIds, UUID viewer) {
        Map<UUID, CommunityProfile> rows = profiles.findAll(accountIds).stream()
                .collect(Collectors.toMap(CommunityProfile::accountId, Function.identity()));
        Map<UUID, ProfileSummary> out = new LinkedHashMap<>();
        for (UUID id : accountIds) {
            CommunityProfile p = rows.get(id);
            out.put(id, new ProfileSummary(id, p == null ? null : p.displayName(), p == null ? null : p.username(),
                    false));
        }
        return out;
    }
}
