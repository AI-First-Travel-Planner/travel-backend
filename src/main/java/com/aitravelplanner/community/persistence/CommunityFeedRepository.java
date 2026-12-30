package com.aitravelplanner.community.persistence;

import com.aitravelplanner.community.application.SharedTripAccess;
import com.aitravelplanner.community.domain.FeedTab;
import com.aitravelplanner.community.domain.PostKind;
import com.aitravelplanner.community.persistence.SharedTripRepository.Page;
import com.aitravelplanner.community.persistence.SharedTripRepository.Row;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Bảng tin Khám phá (TASK-056, {@code community-api.md} §2.7): đọc {@code community_shared_trip} lọc theo theo dõi,
 * bài đã ẩn, người đã ẩn, chặn hai chiều (bảng của module {@code community}). Một truy vấn trang (kèm tổng), một truy
 * vấn đếm khi trang rỗng.
 */
@Repository
public class CommunityFeedRepository {

    private static final RowMapper<CheckInRepository.Row> CHECK_IN_ROW = CheckInRepository.mapper("ci_");

    private final NamedParameterJdbcTemplate named;

    public CommunityFeedRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /**
     * Chuyến {@code public} theo {@code tab}, mới đổi chia sẻ trước ({@code content_updated_at DESC, id DESC}).
     *
     * @param tripIds {@code null} ⇒ không lọc điểm đến; rỗng ⇒ không có bài nào
     */
    public Page<Row> page(UUID viewer, FeedTab tab, Collection<UUID> tripIds, int limit, int offset) {
        if (tripIds != null && tripIds.isEmpty()) {
            return new Page<>(List.of(), 0);
        }
        MapSqlParameterSource p = new MapSqlParameterSource("viewer", viewer)
                .addValue("limit", limit).addValue("offset", offset);
        String where = where(tab, tripIds, p);
        List<Object[]> rows = named.query("SELECT st.*, count(*) OVER () AS total FROM community_shared_trip st "
                        + where + " ORDER BY st.content_updated_at DESC, st.id DESC LIMIT :limit OFFSET :offset", p,
                (rs, i) -> new Object[]{SharedTripRepository.ROW.mapRow(rs, i), rs.getLong("total")});
        long total;
        if (rows.isEmpty()) {
            Long n = named.queryForObject("SELECT count(*) FROM community_shared_trip st " + where, p, Long.class);
            total = n == null ? 0 : n;
        } else {
            total = (long) rows.get(0)[1];
        }
        return new Page<>(rows.stream().map(r -> (Row) r[0]).toList(), total);
    }

    /**
     * Cả hai loại bài theo {@code tab}, xếp chung: chuyến theo lần đổi chia sẻ gần nhất, bài check-in theo lúc đăng
     * (TASK-188 FR-T188-2). Quyền xem, dòng dữ liệu và tổng trong một câu lệnh nên không lệch nhau.
     *
     * @param destinationId {@code null} ⇒ không lọc; khác thì {@code tripIds} là các chuyến có điểm đến đó
     */
    public Page<Entry> pageOfAllKinds(UUID viewer, FeedTab tab, UUID destinationId, Collection<UUID> tripIds,
                                      int limit, int offset) {
        MapSqlParameterSource p = new MapSqlParameterSource("viewer", viewer).addValue("limit", limit)
                .addValue("offset", offset).addValue("destination", destinationId);
        String all = "SELECT 'shared_trip' AS kind, st.id, st.content_updated_at AS at FROM community_shared_trip st "
                + where(tab, destinationId == null ? null : tripIds, p)
                + " UNION ALL SELECT 'check_in', ci.id, ci.created_at FROM community_check_in ci "
                + whereCheckIn(tab, destinationId != null);
        List<Object[]> rows = named.query("WITH page AS (SELECT x.*, count(*) OVER () AS total FROM (" + all + ") x "
                        + "ORDER BY x.at DESC, x.id DESC LIMIT :limit OFFSET :offset) "
                        + "SELECT page.kind AS feed_kind, page.total AS feed_total, st.*, "
                        + CheckInRepository.columns("ci", "ci_") + " FROM page "
                        + "LEFT JOIN community_shared_trip st ON page.kind = 'shared_trip' AND st.id = page.id "
                        + "LEFT JOIN community_check_in ci ON page.kind = 'check_in' AND ci.id = page.id "
                        + "ORDER BY page.at DESC, page.id DESC", p,
                (rs, i) -> new Object[]{switch (PostKind.fromValue(rs.getString("feed_kind"))) {
                    case SHARED_TRIP -> new Entry(SharedTripRepository.ROW.mapRow(rs, i), null);
                    case CHECK_IN -> new Entry(null, CHECK_IN_ROW.mapRow(rs, i));
                }, rs.getLong("feed_total")});
        long total;
        if (rows.isEmpty()) {
            Long n = named.queryForObject("SELECT count(*) FROM (" + all + ") x", p, Long.class);
            total = n == null ? 0 : n;
        } else {
            total = (long) rows.get(0)[1];
        }
        return new Page<>(rows.stream().map(r -> (Entry) r[0]).toList(), total);
    }

    /** Một mục bảng tin: đúng một trong hai dòng khác {@code null}. */
    public record Entry(Row sharedTrip, CheckInRepository.Row checkIn) {
    }

    private static String whereCheckIn(FeedTab tab, boolean byDestination) {
        String sql = "WHERE " + SharedTripAccess.notBlockedSql("ci")
                + " AND NOT EXISTS (SELECT 1 FROM community_hidden_post hp WHERE hp.account_id = :viewer "
                + "AND hp.post_id = ci.id) AND NOT EXISTS (SELECT 1 FROM community_hidden_author ha "
                + "WHERE ha.account_id = :viewer AND ha.author_id = ci.owner_id)";
        sql += tab == FeedTab.FOLLOWING
                ? " AND ci.visibility IN ('public', 'followers') AND ci.owner_id <> :viewer AND EXISTS (SELECT 1 "
                + "FROM community_follow f WHERE f.follower_id = :viewer AND f.followee_id = ci.owner_id)"
                : " AND ci.visibility = 'public'";
        return byDestination ? sql + " AND ci.destination_id = :destination" : sql;
    }

    private static String where(FeedTab tab, Collection<UUID> tripIds, MapSqlParameterSource p) {
        StringBuilder sql = new StringBuilder("WHERE st.level = 'public' AND ")
                .append(SharedTripAccess.notBlockedSql("st"))
                .append(" AND NOT EXISTS (SELECT 1 FROM community_hidden_post hp WHERE hp.account_id = :viewer "
                        + "AND hp.post_id = st.id)")
                .append(" AND NOT EXISTS (SELECT 1 FROM community_hidden_author ha WHERE ha.account_id = :viewer "
                        + "AND ha.author_id = st.owner_id)");
        if (tab == FeedTab.FOLLOWING) {
            sql.append(" AND st.owner_id <> :viewer AND EXISTS (SELECT 1 FROM community_follow f "
                    + "WHERE f.follower_id = :viewer AND f.followee_id = st.owner_id)");
        }
        if (tripIds != null) {
            // Một tham số mảng, không phải một tham số mỗi id: tập id lớn không vượt giới hạn bind của JDBC.
            sql.append(" AND st.trip_id = ANY (CAST(:tripIds AS uuid[]))");
            p.addValue("tripIds", tripIds.stream().map(UUID::toString).toArray(String[]::new));
        }
        return sql.toString();
    }
}
