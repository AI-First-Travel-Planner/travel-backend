package com.aitravelplanner.community.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Bảng {@code community_follow} (V20, TASK-047). Câu lệnh tham gia giao dịch đang mở. */
@Repository
public class CommunityFollowRepository {

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public CommunityFollowRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    /** @return 1 khi thêm dòng mới, 0 khi đã theo dõi. */
    public int insert(UUID follower, UUID followee, Instant now) {
        return jdbc.update("INSERT INTO community_follow (follower_id, followee_id, created_at) VALUES (?, ?, ?) "
                + "ON CONFLICT DO NOTHING", follower, followee, Timestamp.from(now));
    }

    public void delete(UUID follower, UUID followee) {
        jdbc.update("DELETE FROM community_follow WHERE follower_id = ? AND followee_id = ?", follower, followee);
    }

    /** Xoá theo dõi cả hai chiều giữa {@code a} và {@code b}. */
    public void deleteBothWays(UUID a, UUID b) {
        jdbc.update("DELETE FROM community_follow WHERE (follower_id = ? AND followee_id = ?) "
                + "OR (follower_id = ? AND followee_id = ?)", a, b, b, a);
    }

    public int followerCount(UUID accountId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM community_follow WHERE followee_id = ?", Integer.class,
                accountId);
        return n == null ? 0 : n;
    }

    public int followingCount(UUID accountId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM community_follow WHERE follower_id = ?", Integer.class,
                accountId);
        return n == null ? 0 : n;
    }

    /**
     * Một trang người theo dõi ({@code followers = true}) hoặc người được theo dõi của {@code owner}, mới theo dõi
     * trước; bỏ người có chặn hai chiều với {@code viewer} (TASK-051).
     */
    public Page page(UUID owner, boolean followers, UUID viewer, int limit, int offset) {
        // Tổng tính cùng câu lệnh (count(*) OVER ()) để khớp đúng các dòng trả về; trang rỗng (offset quá cuối) thì
        // không có dòng mang tổng nên đếm riêng.
        long[] total = {-1};
        List<UUID> ids = jdbc.query("SELECT " + other(followers) + ", count(*) OVER () AS total FROM community_follow f "
                        + "WHERE " + self(followers) + " = ? " + notBlocked(followers)
                        + " ORDER BY f.created_at DESC, " + other(followers) + " LIMIT ? OFFSET ?",
                (rs, i) -> {
                    total[0] = rs.getLong("total");
                    return rs.getObject(1, UUID.class);
                }, owner, viewer, viewer, limit, offset);
        return new Page(ids, ids.isEmpty() ? count(owner, followers, viewer) : total[0]);
    }

    public record Page(List<UUID> ids, long total) {
    }

    /** Tổng của {@link #page} (cùng điều kiện lọc). */
    public long count(UUID owner, boolean followers, UUID viewer) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM community_follow f WHERE " + self(followers) + " = ? "
                + notBlocked(followers), Long.class, owner, viewer, viewer);
        return n == null ? 0 : n;
    }

    private static String self(boolean followers) {
        return followers ? "f.followee_id" : "f.follower_id";
    }

    private static String other(boolean followers) {
        return followers ? "f.follower_id" : "f.followee_id";
    }

    private static String notBlocked(boolean followers) {
        String o = other(followers);
        return "AND NOT EXISTS (SELECT 1 FROM community_block b WHERE (b.blocker_id = ? AND b.blocked_id = " + o
                + ") OR (b.blocked_id = ? AND b.blocker_id = " + o + "))";
    }

    /** Trong {@code accountIds}, những người {@code viewer} đang theo dõi. */
    public Set<UUID> followedBy(UUID viewer, Collection<UUID> accountIds) {
        if (accountIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(named.query("SELECT followee_id FROM community_follow WHERE follower_id = :viewer "
                        + "AND followee_id IN (:ids)",
                new MapSqlParameterSource("viewer", viewer).addValue("ids", accountIds),
                (rs, i) -> rs.getObject(1, UUID.class)));
    }

    /** Người {@code account} theo dõi và người theo dõi {@code account}. */
    public Set<UUID> connectedWith(UUID account) {
        return new HashSet<>(jdbc.query("SELECT followee_id FROM community_follow WHERE follower_id = ? "
                        + "UNION SELECT follower_id FROM community_follow WHERE followee_id = ?",
                (rs, i) -> rs.getObject(1, UUID.class), account, account));
    }
}
