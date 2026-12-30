package com.aitravelplanner.community.application;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.domain.CommunityProfile;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.domain.ProfileVisibility;
import com.aitravelplanner.community.persistence.CommunityBlockRepository;
import com.aitravelplanner.community.persistence.CommunityFollowRepository;
import com.aitravelplanner.community.persistence.CommunityHideRepository;
import com.aitravelplanner.community.persistence.CommunityProfileRepository;
import com.aitravelplanner.community.persistence.HiddenPostRepository;
import com.aitravelplanner.media.application.MediaService;
import com.aitravelplanner.media.domain.MediaRef;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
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
    private final CommunityBlockRepository blocks;
    private final CommunityHideRepository hides;
    private final HiddenPostRepository hiddenPosts;
    private final AccountService accounts;
    private final MediaService media;

    public CommunityAccess(CommunityProfileRepository profiles, CommunityFollowRepository follows,
                           CommunityBlockRepository blocks, CommunityHideRepository hides,
                           HiddenPostRepository hiddenPosts, AccountService accounts, MediaService media) {
        this.profiles = profiles;
        this.follows = follows;
        this.blocks = blocks;
        this.hides = hides;
        this.hiddenPosts = hiddenPosts;
        this.accounts = accounts;
        this.media = media;
    }

    /** Người đăng {@code viewer} đã ẩn khỏi bảng tin (TASK-049; bảng tin dùng ở TASK-056). */
    public Set<UUID> hiddenAuthors(UUID viewer) {
        return hides.hiddenBy(viewer);
    }

    /** Bài (cả hai loại) {@code viewer} đã ẩn khỏi bảng tin (TASK-055; lọc ở TASK-056, TASK-065). */
    public Set<UUID> hiddenPosts(UUID viewer) {
        return hiddenPosts.hiddenBy(viewer);
    }

    /** {@code a} chặn {@code b} hoặc {@code b} chặn {@code a} (R-12.1). */
    public boolean isBlockedEitherWay(UUID a, UUID b) {
        return blocks.exists(a, b) || blocks.exists(b, a);
    }

    /**
     * Xem danh sách bài ở trang của {@code owner}: chính họ luôn được; không có tài khoản hoặc chặn hai chiều ⇒ như
     * không có (R-12.1); hồ sơ riêng tư ⇒ {@code 403} (R-12.4).
     */
    public void requireOpenProfile(UUID owner, UUID viewer) {
        if (viewer.equals(owner)) {
            return;
        }
        if (!accounts.exists(owner) || isBlockedEitherWay(owner, viewer)) {
            throw new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND);
        }
        boolean isPublic = profiles.find(owner).map(CommunityProfile::visibility)
                .orElse(ProfileVisibility.PRIVATE) == ProfileVisibility.PUBLIC;
        if (!isPublic) {
            throw new ApiException(ErrorCode.COMMUNITY_PROFILE_PRIVATE);
        }
    }

    /** Mọi người {@code viewer} chặn hoặc đã chặn {@code viewer}. */
    public Set<UUID> blockedEitherWay(UUID viewer) {
        return blocks.eitherWay(viewer);
    }

    /** Như {@link #summaries(Collection, UUID)}; {@code excludeBlocked} ⇒ bỏ người chặn hai chiều với người xem. */
    public Map<UUID, ProfileSummary> summaries(Collection<UUID> accountIds, UUID viewer, boolean excludeBlocked) {
        if (!excludeBlocked || accountIds.isEmpty()) {
            return summaries(accountIds, viewer);
        }
        Set<UUID> hidden = blockedEitherWay(viewer);
        return summaries(accountIds.stream().filter(id -> !hidden.contains(id)).toList(), viewer);
    }

    /**
     * {@code ProfileSummary} cho từng id, giữ thứ tự vào; tên lấy từ tài khoản (TASK-067), có cả khi chưa có hồ sơ;
     * chưa có hồ sơ ⇒ {@code username} {@code null}. Không lọc chặn, nhưng một bên đã chặn thì {@code avatar}
     * {@code null}. Ảnh là ảnh hiện tại, đọc theo lô.
     */
    public Map<UUID, ProfileSummary> summaries(Collection<UUID> accountIds, UUID viewer) {
        Map<UUID, CommunityProfile> rows = profiles.findAll(accountIds).stream()
                .collect(Collectors.toMap(CommunityProfile::accountId, Function.identity()));
        Set<UUID> following = follows.followedBy(viewer, accountIds);
        Map<UUID, String> names = accounts.displayNames(accountIds);
        Map<UUID, MediaRef> avatars = avatars(rows.values(), viewer);
        Map<UUID, ProfileSummary> out = new LinkedHashMap<>();
        for (UUID id : accountIds) {
            CommunityProfile p = rows.get(id);
            out.put(id, new ProfileSummary(id, names.get(id), p == null ? null : p.username(),
                    avatars.get(id), following.contains(id)));
        }
        return out;
    }

    /** Theo tài khoản; không ai có ảnh ⇒ không truy vấn thêm (TASK-177 FR-T177-3). */
    private Map<UUID, MediaRef> avatars(Collection<CommunityProfile> people, UUID viewer) {
        List<CommunityProfile> withAvatar = people.stream().filter(p -> p.avatarMediaId() != null).toList();
        if (withAvatar.isEmpty()) {
            return Map.of();
        }
        Set<UUID> blocked = blockedEitherWay(viewer);
        Map<UUID, MediaRef> refs = media.refs(withAvatar.stream().map(CommunityProfile::avatarMediaId).toList());
        Map<UUID, MediaRef> out = new HashMap<>();
        for (CommunityProfile p : withAvatar) {
            if (!blocked.contains(p.accountId())) {
                out.put(p.accountId(), refs.get(p.avatarMediaId()));
            }
        }
        return out;
    }
}
