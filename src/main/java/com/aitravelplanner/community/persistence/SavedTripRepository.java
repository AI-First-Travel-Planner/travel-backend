package com.aitravelplanner.community.persistence;

import com.aitravelplanner.community.application.SharedTripAccess;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Bảng {@code community_saved_trip} (TASK-062, {@code V30}). */
@Repository
public class SavedTripRepository {

    private final NamedParameterJdbcTemplate named;

    public SavedTripRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /** Lưu lặp lại không thêm dòng, giữ {@code saved_at} cũ. @return {@code saved_at} hiện tại */
    public Instant save(UUID account, UUID sharedTripId, Instant now) {
        MapSqlParameterSource p = new MapSqlParameterSource("account", account).addValue("shared", sharedTripId)
                .addValue("at", Timestamp.from(now));
        named.update("INSERT INTO community_saved_trip (account_id, shared_trip_id, saved_at) "
                + "VALUES (:account, :shared, :at) ON CONFLICT DO NOTHING", p);
        return named.queryForObject("SELECT saved_at FROM community_saved_trip WHERE account_id = :account "
                + "AND shared_trip_id = :shared", p, Timestamp.class).toInstant();
    }

    public void delete(UUID account, UUID sharedTripId) {
        named.update("DELETE FROM community_saved_trip WHERE account_id = :account AND shared_trip_id = :shared",
                new MapSqlParameterSource("account", account).addValue("shared", sharedTripId));
    }

    /** Số lượt lưu và {@code viewer} đã lưu chưa, theo lô; chưa ai lưu ⇒ không có khoá. */
    public Map<UUID, Saves> savesOf(Collection<UUID> sharedTripIds, UUID viewer) {
        Map<UUID, Saves> out = new HashMap<>();
        if (sharedTripIds.isEmpty()) {
            return out;
        }
        named.query("SELECT shared_trip_id, count(*) AS n, bool_or(account_id = :viewer) AS mine "
                        + "FROM community_saved_trip WHERE shared_trip_id = ANY (CAST(:ids AS uuid[])) "
                        + "GROUP BY shared_trip_id",
                new MapSqlParameterSource("viewer", viewer)
                        .addValue("ids", sharedTripIds.stream().map(UUID::toString).toArray(String[]::new)),
                rs -> {
                    out.put(rs.getObject("shared_trip_id", UUID.class),
                            new Saves(rs.getInt("n"), rs.getBoolean("mine")));
                });
        return out;
    }

    /**
     * Chuyến {@code viewer} đã lưu mà còn xem được ({@link SharedTripAccess#visibleSql}), lưu gần nhất trước; mất quyền
     * ⇒ không hiện, dòng vẫn giữ. {@code total} đếm sau khi lọc.
     */
    public SharedTripRepository.Page<Saved> pageVisible(UUID viewer, int limit, int offset) {
        String from = " FROM community_saved_trip sv JOIN community_shared_trip st ON st.id = sv.shared_trip_id "
                + "WHERE sv.account_id = :viewer AND " + SharedTripAccess.visibleSql("st");
        MapSqlParameterSource p = new MapSqlParameterSource("viewer", viewer).addValue("limit", limit)
                .addValue("offset", offset);
        List<Object[]> rows = named.query("SELECT st.*, sv.saved_at AS sv_saved_at, count(*) OVER () AS total" + from
                        + " ORDER BY sv.saved_at DESC, st.id LIMIT :limit OFFSET :offset", p,
                (rs, i) -> new Object[]{new Saved(SharedTripRepository.ROW.mapRow(rs, i),
                        rs.getTimestamp("sv_saved_at").toInstant()), rs.getLong("total")});
        long total;
        if (rows.isEmpty()) {
            Long n = named.queryForObject("SELECT count(*)" + from, p, Long.class);
            total = n == null ? 0 : n;
        } else {
            total = (long) rows.get(0)[1];
        }
        return new SharedTripRepository.Page<>(rows.stream().map(r -> (Saved) r[0]).toList(), total);
    }

    public record Saved(SharedTripRepository.Row row, Instant savedAt) {
    }

    public record Saves(int count, boolean savedByViewer) {
        public static final Saves NONE = new Saves(0, false);
    }
}
