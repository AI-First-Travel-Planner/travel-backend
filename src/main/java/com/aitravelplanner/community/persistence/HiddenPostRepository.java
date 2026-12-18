package com.aitravelplanner.community.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Bảng {@code community_hidden_post} (V24, TASK-055). Câu lệnh tham gia giao dịch đang mở. */
@Repository
public class HiddenPostRepository {

    private final JdbcTemplate jdbc;

    public HiddenPostRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID account, UUID sharedTripId, Instant now) {
        jdbc.update("INSERT INTO community_hidden_post (account_id, shared_trip_id, created_at) VALUES (?, ?, ?) "
                + "ON CONFLICT DO NOTHING", account, sharedTripId, Timestamp.from(now));
    }

    public void delete(UUID account, UUID sharedTripId) {
        jdbc.update("DELETE FROM community_hidden_post WHERE account_id = ? AND shared_trip_id = ?", account,
                sharedTripId);
    }

    public Set<UUID> hiddenBy(UUID account) {
        return new HashSet<>(jdbc.query("SELECT shared_trip_id FROM community_hidden_post WHERE account_id = ?",
                (rs, i) -> rs.getObject(1, UUID.class), account));
    }
}
