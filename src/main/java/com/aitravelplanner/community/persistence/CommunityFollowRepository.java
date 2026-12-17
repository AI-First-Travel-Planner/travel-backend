package com.aitravelplanner.community.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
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

    public void insert(UUID follower, UUID followee, Instant now) {
        jdbc.update("INSERT INTO community_follow (follower_id, followee_id, created_at) VALUES (?, ?, ?) "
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
}
