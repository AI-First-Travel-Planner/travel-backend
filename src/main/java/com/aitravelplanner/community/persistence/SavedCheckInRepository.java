package com.aitravelplanner.community.persistence;

import com.aitravelplanner.community.application.CheckInAccess;
import com.aitravelplanner.community.persistence.SavedTripRepository.Saves;
import com.aitravelplanner.community.persistence.SharedTripRepository.Page;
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

/** Bảng {@code community_saved_check_in} (V47, TASK-188). Tham gia giao dịch đang mở. */
@Repository
public class SavedCheckInRepository {

    private final NamedParameterJdbcTemplate named;

    public SavedCheckInRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /** Lưu lặp lại không thêm dòng, giữ {@code saved_at} cũ. @return {@code saved_at} hiện tại */
    public Instant save(UUID account, UUID checkInId, Instant now) {
        MapSqlParameterSource p = new MapSqlParameterSource("account", account).addValue("post", checkInId)
                .addValue("at", Timestamp.from(now));
        named.update("INSERT INTO community_saved_check_in (account_id, check_in_id, saved_at) "
                + "VALUES (:account, :post, :at) ON CONFLICT DO NOTHING", p);
        return named.queryForObject("SELECT saved_at FROM community_saved_check_in WHERE account_id = :account "
                + "AND check_in_id = :post", p, Timestamp.class).toInstant();
    }

    public void delete(UUID account, UUID checkInId) {
        named.update("DELETE FROM community_saved_check_in WHERE account_id = :account AND check_in_id = :post",
                new MapSqlParameterSource("account", account).addValue("post", checkInId));
    }

    /** Số lượt lưu và {@code viewer} đã lưu chưa, theo lô; chưa ai lưu ⇒ không có khoá. */
    public Map<UUID, Saves> savesOf(Collection<UUID> checkInIds, UUID viewer) {
        Map<UUID, Saves> out = new HashMap<>();
        if (checkInIds.isEmpty()) {
            return out;
        }
        named.query("SELECT check_in_id, count(*) AS n, bool_or(account_id = :viewer) AS mine "
                        + "FROM community_saved_check_in WHERE check_in_id = ANY (CAST(:ids AS uuid[])) "
                        + "GROUP BY check_in_id",
                new MapSqlParameterSource("viewer", viewer)
                        .addValue("ids", checkInIds.stream().map(UUID::toString).toArray(String[]::new)),
                rs -> {
                    out.put(rs.getObject("check_in_id", UUID.class),
                            new Saves(rs.getInt("n"), rs.getBoolean("mine")));
                });
        return out;
    }

    /** Bài {@code viewer} đã lưu mà còn xem được, lưu gần nhất trước; mất quyền ⇒ không hiện, dòng vẫn giữ. */
    public Page<Saved> pageVisible(UUID viewer, int limit, int offset) {
        String from = " FROM community_saved_check_in sv JOIN community_check_in ci ON ci.id = sv.check_in_id "
                + "WHERE sv.account_id = :viewer AND " + CheckInAccess.visibleSql("ci");
        MapSqlParameterSource p = new MapSqlParameterSource("viewer", viewer).addValue("limit", limit)
                .addValue("offset", offset);
        List<Object[]> rows = named.query("SELECT ci.*, sv.saved_at AS sv_saved_at, count(*) OVER () AS total" + from
                        + " ORDER BY sv.saved_at DESC, ci.id LIMIT :limit OFFSET :offset", p,
                (rs, i) -> new Object[]{new Saved(CheckInRepository.ROW.mapRow(rs, i),
                        rs.getTimestamp("sv_saved_at").toInstant()), rs.getLong("total")});
        long total;
        if (rows.isEmpty()) {
            Long n = named.queryForObject("SELECT count(*)" + from, p, Long.class);
            total = n == null ? 0 : n;
        } else {
            total = (long) rows.get(0)[1];
        }
        return new Page<>(rows.stream().map(r -> (Saved) r[0]).toList(), total);
    }

    public record Saved(CheckInRepository.Row row, Instant savedAt) {
    }
}
