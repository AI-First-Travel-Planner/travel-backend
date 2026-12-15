package com.aitravelplanner.social.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.social.persistence.SocialFollowEntity;
import com.aitravelplanner.social.persistence.SocialFollowRepository;
import com.aitravelplanner.social.persistence.SocialProfileEntity;
import com.aitravelplanner.social.persistence.SocialProfileRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Follow/unfollow relationships between accounts in the social module. */
@Service
public class SocialFollowService {

    private final SocialFollowRepository followRepository;
    private final SocialProfileRepository profileRepository;

    public SocialFollowService(SocialFollowRepository followRepository, SocialProfileRepository profileRepository) {
        this.followRepository = followRepository;
        this.profileRepository = profileRepository;
    }

    public record FollowStats(long followerCount, long followingCount, boolean following) {
    }

    /** Một dòng trong danh sách người theo dõi / đang theo dõi; tên và ảnh {@code null} khi chưa có hồ sơ công khai. */
    public record FollowEntry(UUID accountId, String displayName, String avatarUrl, LocalDateTime followedAt) {
    }

    /**
     * Theo dõi (idempotent, an toàn khi đua). Tự theo dõi ⇒ {@code COMMON_VALIDATION_FAILED}; tài khoản đích không tồn
     * tại ⇒ {@code COMMON_NOT_FOUND} (không để khoá ngoại ném 500).
     */
    @Transactional
    public FollowStats follow(UUID followerId, UUID targetAccountId) {
        if (followerId.equals(targetAccountId)) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
        }
        requireAccount(targetAccountId);
        followRepository.insertIfAbsent(UuidV7.next(), followerId, targetAccountId, LocalDateTime.now());
        return statsOf(targetAccountId, followerId);
    }

    @Transactional
    public FollowStats unfollow(UUID followerId, UUID targetAccountId) {
        followRepository.deleteRelation(followerId, targetAccountId);
        return statsOf(targetAccountId, followerId);
    }

    @Transactional(readOnly = true)
    public FollowStats statsOf(UUID targetAccountId, UUID viewerAccountId) {
        long followers = followRepository.countByFollowingId(targetAccountId);
        long following = followRepository.countByFollowerId(targetAccountId);
        boolean isFollowing = viewerAccountId != null
                && !viewerAccountId.equals(targetAccountId)
                && followRepository.existsByFollowerIdAndFollowingId(viewerAccountId, targetAccountId);
        return new FollowStats(followers, following, isFollowing);
    }

    /** Những người đang theo dõi {@code accountId}, mới theo dõi trước. */
    @Transactional(readOnly = true)
    public Page<FollowEntry> followersOf(UUID accountId, int page, int size) {
        requireAccount(accountId);
        Page<SocialFollowEntity> rows = followRepository.findFollowers(accountId, PageRequest.of(page, size));
        return withProfiles(rows, SocialFollowEntity::getFollowerId);
    }

    /** Những người {@code accountId} đang theo dõi, mới theo dõi trước. */
    @Transactional(readOnly = true)
    public Page<FollowEntry> followingOf(UUID accountId, int page, int size) {
        requireAccount(accountId);
        Page<SocialFollowEntity> rows = followRepository.findFollowing(accountId, PageRequest.of(page, size));
        return withProfiles(rows, SocialFollowEntity::getFollowingId);
    }

    /** Ghép hồ sơ công khai cho cả trang bằng một truy vấn (không N+1). */
    private Page<FollowEntry> withProfiles(Page<SocialFollowEntity> rows, Function<SocialFollowEntity, UUID> other) {
        List<UUID> ids = rows.getContent().stream().map(other).toList();
        Map<UUID, SocialProfileEntity> profiles = ids.isEmpty() ? Map.of()
                : profileRepository.findByAccountIdIn(ids).stream()
                        .collect(Collectors.toMap(SocialProfileEntity::getAccountId, Function.identity()));
        return rows.map(f -> {
            UUID id = other.apply(f);
            SocialProfileEntity p = profiles.get(id);
            return new FollowEntry(id, p == null ? null : p.getDisplayName(),
                    p == null ? null : p.getAvatarUrl(), f.getCreatedAt());
        });
    }

    private void requireAccount(UUID accountId) {
        if (!followRepository.accountExists(accountId)) {
            throw new ApiException(ErrorCode.COMMON_NOT_FOUND);
        }
    }
}
