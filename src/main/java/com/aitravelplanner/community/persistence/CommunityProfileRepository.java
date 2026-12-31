package com.aitravelplanner.community.persistence;

import com.aitravelplanner.community.domain.CommunityProfile;
import com.aitravelplanner.community.domain.ProfileVisibility;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Bảng {@code community_profile} (V19, TASK-046). Câu lệnh tham gia giao dịch đang mở. Từ V33 (TASK-067) không đọc, ghi
 * cột {@code display_name}: tên ở tài khoản, service ghép qua {@code AccountService}; {@code displayName} trả ra luôn
 * {@code null}.
 */
@Repository
public class CommunityProfileRepository {

    private static final RowMapper<CommunityProfile> ROW = (rs, i) -> new CommunityProfile(
            rs.getObject("account_id", UUID.class),
            null,
            rs.getString("username"),
            rs.getString("bio"),
            ProfileVisibility.parse(rs.getString("profile_visibility")).orElseThrow(),
            rs.getObject("avatar_media_id", UUID.class));

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public CommunityProfileRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    public Optional<CommunityProfile> find(UUID accountId) {
        return jdbc.query("SELECT * FROM community_profile WHERE account_id = ?", ROW, accountId).stream().findFirst();
    }

    public List<CommunityProfile> findAll(Collection<UUID> accountIds) {
        if (accountIds.isEmpty()) {
            return List.of();
        }
        return named.query("SELECT * FROM community_profile WHERE account_id IN (:ids)",
                new MapSqlParameterSource("ids", accountIds), ROW);
    }

    /**
     * Quan hệ giữa người xem và người được xem, một truy vấn (TASK-050 FR-T050-4). Đọc thẳng bảng theo dõi, chặn, ẩn
     * của module: đổi nghĩa chặn ở {@code CommunityBlockRepository.exists} thì sửa cả chỗ này.
     */
    public Relation relation(UUID viewer, UUID target) {
        return jdbc.queryForObject("SELECT "
                        + "EXISTS (SELECT 1 FROM community_follow WHERE follower_id = ? AND followee_id = ?) AS following, "
                        + "EXISTS (SELECT 1 FROM community_follow WHERE follower_id = ? AND followee_id = ?) AS followed_by, "
                        + "EXISTS (SELECT 1 FROM community_block WHERE blocker_id = ? AND blocked_id = ?) AS blocking, "
                        + "EXISTS (SELECT 1 FROM community_block WHERE blocker_id = ? AND blocked_id = ?) AS blocked_by, "
                        + "EXISTS (SELECT 1 FROM community_hidden_author WHERE account_id = ? AND author_id = ?) AS hidden",
                (rs, i) -> new Relation(rs.getBoolean("following"), rs.getBoolean("followed_by"),
                        rs.getBoolean("blocking"), rs.getBoolean("blocked_by"), rs.getBoolean("hidden")),
                viewer, target, target, viewer, viewer, target, target, viewer, viewer, target);
    }

    public record Relation(boolean isFollowing, boolean isFollowedBy, boolean isBlocking, boolean isBlockedBy,
                           boolean isAuthorHidden) {
    }

    /** Chủ của {@code username} (đã chuẩn hoá), nếu có. */
    public Optional<UUID> ownerOf(String username) {
        return jdbc.query("SELECT account_id FROM community_profile WHERE username = ?",
                (rs, i) -> rs.getObject(1, UUID.class), username).stream().findFirst();
    }

    /** Hồ sơ {@code public}, và hồ sơ có đúng {@code username} (đã chuẩn hoá) dù riêng tư; bỏ {@code viewer}. */
    public Map<UUID, String> searchable(UUID viewer, String username) {
        Map<UUID, String> out = new HashMap<>();
        jdbc.query("SELECT account_id, username FROM community_profile "
                        + "WHERE (profile_visibility = 'public' OR username = ?) AND account_id <> ?",
                rs -> {
                    out.put(rs.getObject(1, UUID.class), rs.getString(2));
                }, username, viewer);
        return out;
    }

    /**
     * Ghi cả hồ sơ. Trùng {@code username} ⇒ {@code DuplicateKeyException} từ ràng buộc
     * {@code uq_community_profile_username}; hai lần chèn đầu song song cùng tài khoản gặp nhau ở {@code ON CONFLICT}.
     * Không ghi ảnh đại diện: ảnh chỉ đổi qua {@link #setAvatar}.
     */
    public void upsert(CommunityProfile p, Instant now) {
        jdbc.update("INSERT INTO community_profile (account_id, username, bio, profile_visibility, "
                        + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT (account_id) DO UPDATE SET "
                        + "username = EXCLUDED.username, bio = EXCLUDED.bio, "
                        + "profile_visibility = EXCLUDED.profile_visibility, updated_at = EXCLUDED.updated_at",
                p.accountId(), p.username(), p.bio(), p.visibility().value(),
                Timestamp.from(now), Timestamp.from(now));
    }

    /** Có dòng hồ sơ để gắn ảnh khi người dùng chưa lưu hồ sơ (TASK-176): dòng trống, {@code private}. */
    public void ensureRow(UUID accountId, Instant now) {
        jdbc.update("INSERT INTO community_profile (account_id, profile_visibility, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?) ON CONFLICT (account_id) DO NOTHING",
                accountId, ProfileVisibility.PRIVATE.value(), Timestamp.from(now), Timestamp.from(now));
    }

    /** Ảnh đại diện hiện tại, khoá dòng hồ sơ tới hết giao dịch. Chưa có hồ sơ hoặc chưa có ảnh ⇒ rỗng. */
    public Optional<UUID> lockAvatar(UUID accountId) {
        return jdbc.query("SELECT avatar_media_id FROM community_profile WHERE account_id = ? FOR UPDATE",
                        (rs, i) -> Optional.ofNullable(rs.getObject(1, UUID.class)), accountId)
                .stream().findFirst().flatMap(Function.identity());
    }

    /** @param mediaId {@code null} ⇒ bỏ ảnh */
    public void setAvatar(UUID accountId, UUID mediaId, Instant now) {
        jdbc.update("UPDATE community_profile SET avatar_media_id = ?, updated_at = ? WHERE account_id = ?",
                mediaId, Timestamp.from(now), accountId);
    }

    /** Các mã trong {@code mediaIds} đang là ảnh đại diện của ai đó. */
    public Set<UUID> avatarsAmong(Collection<UUID> mediaIds) {
        if (mediaIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(named.queryForList("SELECT avatar_media_id FROM community_profile "
                + "WHERE avatar_media_id IN (:ids)", new MapSqlParameterSource("ids", mediaIds), UUID.class));
    }

    /** Dữ liệu mẫu §5: chạy lại không đổi. */
    /** @return {@code true} nếu vừa thêm dòng, {@code false} nếu đã có. */
    public boolean seed(CommunityProfile p, Instant now) {
        return jdbc.update("INSERT INTO community_profile (account_id, username, bio, profile_visibility, "
                        + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                p.accountId(), p.username(), p.bio(), p.visibility().value(),
                Timestamp.from(now), Timestamp.from(now)) == 1;
    }
}
