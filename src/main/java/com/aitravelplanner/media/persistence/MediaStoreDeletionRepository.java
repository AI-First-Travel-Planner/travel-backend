package com.aitravelplanner.media.persistence;

import com.aitravelplanner.common.id.UuidV7;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Hàng chờ xoá byte ảnh ở kho ({@code media_store_deletion}, {@code V36}; ADR-E11 mục 6). */
@Repository
public class MediaStoreDeletionRepository {

    public record Due(UUID id, String storePublicId, int attempts, Instant createdAt, Instant finalSweepAt) {
    }

    private final NamedParameterJdbcTemplate named;

    public MediaStoreDeletionRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /**
     * Xếp xoá ngay; nếu xoá xong trước {@code finalSweepAt} thì xoá lại một lần ở mốc đó (TASK-070 FR-T070-7). Đã có ⇒
     * lùi mốc cuối nếu mốc mới muộn hơn.
     */
    public void enqueue(String storePublicId, Instant now, Instant finalSweepAt) {
        named.update("INSERT INTO media_store_deletion (id, store_public_id, created_at, next_attempt_at, final_sweep_at) "
                        + "VALUES (:id, :publicId, :now, :now, :sweep) ON CONFLICT (store_public_id) DO UPDATE SET "
                        + "final_sweep_at = GREATEST(media_store_deletion.final_sweep_at, EXCLUDED.final_sweep_at)",
                new MapSqlParameterSource("id", UuidV7.next()).addValue("publicId", storePublicId)
                        .addValue("now", Timestamp.from(now)).addValue("sweep", Timestamp.from(finalSweepAt)));
    }

    /** Trong giao dịch: nhận tối đa {@code limit} dòng đến hạn và giữ tới {@code leaseUntil}. */
    public List<Due> claim(Instant now, Instant leaseUntil, int limit) {
        return named.query("UPDATE media_store_deletion SET next_attempt_at = :lease WHERE id IN ("
                        + "SELECT id FROM media_store_deletion WHERE next_attempt_at <= :now ORDER BY next_attempt_at "
                        + "LIMIT :limit FOR UPDATE SKIP LOCKED) RETURNING id, store_public_id, attempts, created_at, final_sweep_at",
                new MapSqlParameterSource("now", Timestamp.from(now)).addValue("lease", Timestamp.from(leaseUntil))
                        .addValue("limit", limit),
                (rs, i) -> new Due(rs.getObject("id", UUID.class), rs.getString("store_public_id"),
                        rs.getInt("attempts"), rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("final_sweep_at").toInstant()));
    }

    public void delete(UUID id) {
        named.update("DELETE FROM media_store_deletion WHERE id = :id", new MapSqlParameterSource("id", id));
    }

    /** Đã xoá được nhưng chưa tới mốc cuối: hẹn xoá lại ở mốc cuối, đặt lại số lần lỗi. */
    public void sweepAgainAt(UUID id, Instant at) {
        named.update("UPDATE media_store_deletion SET attempts = 0, next_attempt_at = :at WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("at", Timestamp.from(at)));
    }

    public void retryAt(UUID id, int attempts, Instant next) {
        named.update("UPDATE media_store_deletion SET attempts = :attempts, next_attempt_at = :next WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("attempts", attempts)
                        .addValue("next", Timestamp.from(next)));
    }
}
