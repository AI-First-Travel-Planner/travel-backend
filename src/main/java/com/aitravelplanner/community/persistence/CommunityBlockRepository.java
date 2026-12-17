package com.aitravelplanner.community.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Bảng {@code community_block} (V21, TASK-048). Câu lệnh tham gia giao dịch đang mở. */
@Repository
public class CommunityBlockRepository {

    private final JdbcTemplate jdbc;

    public CommunityBlockRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID blocker, UUID blocked, Instant now) {
        jdbc.update("INSERT INTO community_block (blocker_id, blocked_id, created_at) VALUES (?, ?, ?) "
                + "ON CONFLICT DO NOTHING", blocker, blocked, Timestamp.from(now));
    }

    public void delete(UUID blocker, UUID blocked) {
        jdbc.update("DELETE FROM community_block WHERE blocker_id = ? AND blocked_id = ?", blocker, blocked);
    }

    /** {@code blocker} đang chặn {@code blocked}. */
    public boolean exists(UUID blocker, UUID blocked) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM community_block "
                + "WHERE blocker_id = ? AND blocked_id = ?)", Boolean.class, blocker, blocked));
    }

    public Set<UUID> eitherWay(UUID viewer) {
        return new HashSet<>(jdbc.query("SELECT blocked_id FROM community_block WHERE blocker_id = ? "
                        + "UNION SELECT blocker_id FROM community_block WHERE blocked_id = ?",
                (rs, i) -> rs.getObject(1, UUID.class), viewer, viewer));
    }

    /** Người {@code blocker} đã chặn, chặn gần nhất trước. */
    public List<UUID> blockedBy(UUID blocker, int limit, int offset) {
        return jdbc.query("SELECT blocked_id FROM community_block WHERE blocker_id = ? "
                        + "ORDER BY created_at DESC, blocked_id LIMIT ? OFFSET ?",
                (rs, i) -> rs.getObject(1, UUID.class), blocker, limit, offset);
    }

    public long countBlockedBy(UUID blocker) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM community_block WHERE blocker_id = ?", Long.class, blocker);
        return n == null ? 0 : n;
    }
}
