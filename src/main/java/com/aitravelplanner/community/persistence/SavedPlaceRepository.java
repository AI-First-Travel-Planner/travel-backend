package com.aitravelplanner.community.persistence;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Bảng {@code community_saved_place} (TASK-061, {@code V29}). */
@Repository
public class SavedPlaceRepository {

    private final NamedParameterJdbcTemplate named;

    public SavedPlaceRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /** Chưa lưu ⇒ tạo; đã lưu ⇒ thay ghi chú, giữ {@code saved_at}. */
    public Row upsert(UUID account, UUID placeId, String note, Instant now) {
        return named.queryForObject("INSERT INTO community_saved_place (account_id, place_id, note, saved_at) "
                        + "VALUES (:account, :place, :note, :at) ON CONFLICT (account_id, place_id) "
                        + "DO UPDATE SET note = EXCLUDED.note RETURNING note, saved_at",
                new MapSqlParameterSource("account", account).addValue("place", placeId).addValue("note", note)
                        .addValue("at", Timestamp.from(now)),
                (rs, i) -> new Row(rs.getString("note"), rs.getTimestamp("saved_at").toInstant()));
    }

    /** @return có dòng bị xoá */
    public boolean delete(UUID account, UUID placeId) {
        return named.update("DELETE FROM community_saved_place WHERE account_id = :account AND place_id = :place",
                new MapSqlParameterSource("account", account).addValue("place", placeId)) > 0;
    }

    public boolean exists(UUID account, UUID placeId) {
        return Boolean.TRUE.equals(named.queryForObject("SELECT EXISTS (SELECT 1 FROM community_saved_place "
                        + "WHERE account_id = :account AND place_id = :place)",
                new MapSqlParameterSource("account", account).addValue("place", placeId), Boolean.class));
    }

    /** Mọi nơi {@code account} đã lưu, lưu gần nhất trước (TASK-063 lọc nơi ngừng dùng rồi mới phân trang). */
    public List<Saved> allOf(UUID account) {
        return named.query("SELECT place_id, note, saved_at FROM community_saved_place WHERE account_id = :account "
                        + "ORDER BY saved_at DESC, place_id",
                new MapSqlParameterSource("account", account),
                (rs, i) -> new Saved(rs.getObject("place_id", UUID.class), rs.getString("note"),
                        rs.getTimestamp("saved_at").toInstant()));
    }

    public record Saved(UUID placeId, String note, Instant savedAt) {
    }

    public record Row(String note, Instant savedAt) {
    }
}
