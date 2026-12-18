package com.aitravelplanner.community.persistence;

import com.aitravelplanner.community.application.SharedTripAccess;
import com.aitravelplanner.community.domain.FeedTab;
import com.aitravelplanner.community.persistence.SharedTripRepository.Page;
import com.aitravelplanner.community.persistence.SharedTripRepository.Row;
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

    private static String where(FeedTab tab, Collection<UUID> tripIds, MapSqlParameterSource p) {
        StringBuilder sql = new StringBuilder("WHERE st.level = 'public' AND ")
                .append(SharedTripAccess.notBlockedSql("st"))
                .append(" AND NOT EXISTS (SELECT 1 FROM community_hidden_post hp WHERE hp.account_id = :viewer "
                        + "AND hp.shared_trip_id = st.id)")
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
