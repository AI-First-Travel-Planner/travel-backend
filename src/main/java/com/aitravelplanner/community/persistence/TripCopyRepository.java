package com.aitravelplanner.community.persistence;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Bảng {@code community_trip_copy} (TASK-060, {@code V28}). */
@Repository
public class TripCopyRepository {

    private final NamedParameterJdbcTemplate named;

    public TripCopyRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /**
     * Khoá giao dịch theo cặp (người chép, chuyến chia sẻ): hai lần chép song song khác key chạy lần lượt, lần sau thấy
     * bản ghi của lần trước (TASK-060 §6) thay vì vi phạm khoá chính giữa giao dịch.
     */
    public void lock(UUID account, UUID sharedTripId) {
        named.query("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))",
                new MapSqlParameterSource("key", "community_trip_copy:" + account + ":" + sharedTripId),
                rs -> null);
    }

    public Optional<UUID> find(UUID account, UUID sharedTripId) {
        return named.queryForList("SELECT trip_id FROM community_trip_copy WHERE account_id = :account "
                        + "AND shared_trip_id = :shared",
                new MapSqlParameterSource("account", account).addValue("shared", sharedTripId), UUID.class)
                .stream().findFirst();
    }

    public void insert(UUID account, UUID sharedTripId, UUID tripId, Instant now) {
        named.update("INSERT INTO community_trip_copy (account_id, shared_trip_id, trip_id, created_at) "
                        + "VALUES (:account, :shared, :trip, :at)",
                new MapSqlParameterSource("account", account).addValue("shared", sharedTripId)
                        .addValue("trip", tripId).addValue("at", Timestamp.from(now)));
    }

    /** Chuyến {@code account} đã chép từ từng chuyến chia sẻ, theo lô; chưa chép ⇒ không có khoá. */
    public Map<UUID, UUID> copiedTrips(UUID account, Collection<UUID> sharedTripIds) {
        Map<UUID, UUID> out = new HashMap<>();
        if (sharedTripIds.isEmpty()) {
            return out;
        }
        named.query("SELECT shared_trip_id, trip_id FROM community_trip_copy WHERE account_id = :account "
                        + "AND shared_trip_id = ANY (CAST(:ids AS uuid[]))",
                new MapSqlParameterSource("account", account)
                        .addValue("ids", sharedTripIds.stream().map(UUID::toString).toArray(String[]::new)),
                rs -> {
                    out.put(rs.getObject("shared_trip_id", UUID.class), rs.getObject("trip_id", UUID.class));
                });
        return out;
    }
}
