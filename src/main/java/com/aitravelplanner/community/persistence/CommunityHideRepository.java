package com.aitravelplanner.community.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Bảng {@code community_hidden_author} (V22, TASK-049). Câu lệnh tham gia giao dịch đang mở. */
@Repository
public class CommunityHideRepository {

    private final JdbcTemplate jdbc;

    public CommunityHideRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID account, UUID author, Instant now) {
        jdbc.update("INSERT INTO community_hidden_author (account_id, author_id, created_at) VALUES (?, ?, ?) "
                + "ON CONFLICT DO NOTHING", account, author, Timestamp.from(now));
    }

    public void delete(UUID account, UUID author) {
        jdbc.update("DELETE FROM community_hidden_author WHERE account_id = ? AND author_id = ?", account, author);
    }

    public Set<UUID> hiddenBy(UUID account) {
        return new HashSet<>(jdbc.query("SELECT author_id FROM community_hidden_author WHERE account_id = ?",
                (rs, i) -> rs.getObject(1, UUID.class), account));
    }
}
