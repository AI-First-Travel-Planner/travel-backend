package com.aitravelplanner.community.persistence;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/** Bảng {@code community_review} (TASK-064, {@code V31}). */
@Repository
public class PlaceReviewRepository {

    static final RowMapper<Row> ROW = (rs, i) -> new Row(
            rs.getObject("id", UUID.class),
            rs.getObject("account_id", UUID.class),
            rs.getObject("place_id", UUID.class),
            rs.getInt("stars"),
            rs.getString("content"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("updated_at").toInstant());

    private final NamedParameterJdbcTemplate named;

    public PlaceReviewRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /**
     * Một câu: chưa có ⇒ tạo; có rồi ⇒ thay sao, nội dung, {@code updated_at}, giữ {@code id}, {@code created_at}.
     * {@code created} theo {@code xmax = 0} (dòng mới chèn), đúng cả khi hai lần gửi chạy đồng thời.
     */
    public Upserted upsert(UUID id, UUID account, UUID placeId, int stars, String content, Instant now) {
        return named.queryForObject("INSERT INTO community_review (id, account_id, place_id, stars, content, "
                        + "created_at, updated_at) VALUES (:id, :account, :place, :stars, :content, :at, :at) "
                        + "ON CONFLICT (account_id, place_id) DO UPDATE SET stars = EXCLUDED.stars, "
                        + "content = EXCLUDED.content, updated_at = EXCLUDED.updated_at "
                        + "RETURNING *, (xmax = 0) AS created",
                new MapSqlParameterSource("id", id).addValue("account", account).addValue("place", placeId)
                        .addValue("stars", stars).addValue("content", content).addValue("at", Timestamp.from(now)),
                (rs, i) -> new Upserted(ROW.mapRow(rs, i), rs.getBoolean("created")));
    }

    /** @return có dòng bị xoá */
    public boolean delete(UUID account, UUID placeId) {
        return named.update("DELETE FROM community_review WHERE account_id = :account AND place_id = :place",
                new MapSqlParameterSource("account", account).addValue("place", placeId)) > 0;
    }

    /** Dữ liệu mẫu §5: chỉ chèn khi nơi đã nạp vào bảng {@code place} và tài khoản còn; có rồi ⇒ bỏ qua. */
    public void seed(Row r) {
        named.update("INSERT INTO community_review (id, account_id, place_id, stars, content, created_at, updated_at) "
                        + "SELECT :id, :account, :place, :stars, :content, :at, :at "
                        + "WHERE EXISTS (SELECT 1 FROM place WHERE id = :place) "
                        + "AND EXISTS (SELECT 1 FROM account WHERE id = :account) ON CONFLICT DO NOTHING",
                new MapSqlParameterSource("id", r.id()).addValue("account", r.accountId())
                        .addValue("place", r.placeId()).addValue("stars", r.stars())
                        .addValue("content", r.content()).addValue("at", Timestamp.from(r.createdAt())));
    }

    public record Row(UUID id, UUID accountId, UUID placeId, int stars, String content, Instant createdAt,
                      Instant updatedAt) {
    }

    public record Upserted(Row row, boolean created) {
    }
}
