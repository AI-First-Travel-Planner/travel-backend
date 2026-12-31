package com.aitravelplanner.community.persistence;

import com.aitravelplanner.community.application.SharedTripAccess;
import com.aitravelplanner.community.domain.ShareLevel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Bảng {@code community_shared_trip}, {@code community_link_access} (V23, TASK-052). Tham gia giao dịch đang mở. */
@Repository
public class SharedTripRepository {

    static final RowMapper<Row> ROW = (rs, i) -> new Row(
            rs.getObject("id", UUID.class),
            rs.getObject("trip_id", UUID.class),
            rs.getObject("owner_id", UUID.class),
            ShareLevel.parse(rs.getString("level")).orElseThrow(),
            rs.getString("link_token"),
            rs.getBoolean("show_dates"),
            rs.getBoolean("show_cost"),
            rs.getString("caption"),
            instant(rs.getTimestamp("published_at")),
            instant(rs.getTimestamp("content_updated_at")),
            instant(rs.getTimestamp("updated_at")));

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public SharedTripRepository(JdbcTemplate jdbc, NamedParameterJdbcTemplate named) {
        this.jdbc = jdbc;
        this.named = named;
    }

    /** Dòng chia sẻ {@code viewer} được xem ({@link SharedTripAccess#visibleSql}). */
    public Optional<Row> findVisible(UUID id, UUID viewer) {
        return named.query("SELECT st.* FROM community_shared_trip st WHERE st.id = :id AND "
                        + SharedTripAccess.visibleSql("st"),
                new MapSqlParameterSource("id", id).addValue("viewer", viewer), ROW).stream().findFirst();
    }

    /** Dòng mang link hiện tại {@code token}, khác {@code private}, không chặn hai chiều với {@code viewer}. */
    public Optional<Row> findByLink(String token, UUID viewer) {
        return named.query("SELECT st.* FROM community_shared_trip st WHERE st.link_token = :token "
                        + "AND st.level <> 'private' AND " + SharedTripAccess.notBlockedSql("st"),
                new MapSqlParameterSource("token", token).addValue("viewer", viewer), ROW).stream().findFirst();
    }

    /**
     * Ghi quyền mở bằng link của {@code viewer}, chỉ khi {@code token} vẫn là link hiện tại (đổi link, xoá chuyến
     * chen giữa ⇒ không ghi gì). Mở lại ⇒ cập nhật token và giờ.
     */
    public void grantLinkAccess(UUID sharedTripId, UUID viewer, String token, Instant now) {
        jdbc.update("INSERT INTO community_link_access (shared_trip_id, account_id, link_token, granted_at) "
                        + "SELECT id, ?, link_token, ? FROM community_shared_trip WHERE id = ? AND link_token = ? "
                        + "ON CONFLICT (shared_trip_id, account_id) DO UPDATE SET link_token = EXCLUDED.link_token, "
                        + "granted_at = EXCLUDED.granted_at",
                viewer, ts(now), sharedTripId, token);
    }

    /** Dòng trong {@code ids} mà {@code viewer} được xem, không theo thứ tự. */
    public List<Row> findVisible(Collection<UUID> ids, UUID viewer) {
        return named.query("SELECT st.* FROM community_shared_trip st WHERE st.id = ANY (CAST(:ids AS uuid[])) AND "
                        + SharedTripAccess.visibleSql("st"),
                new MapSqlParameterSource("viewer", viewer)
                        .addValue("ids", ids.stream().map(UUID::toString).toArray(String[]::new)), ROW);
    }

    /**
     * Chuyến chia sẻ của {@code owner}: {@code public}, thêm {@code link} khi {@code includeLink}; mới đổi nội dung
     * trước ({@code content_updated_at DESC}). Tổng tính cùng câu lệnh.
     */
    public Page<Row> pageByOwner(UUID owner, boolean includeLink, int limit, int offset) {
        String levels = includeLink ? "('public', 'link')" : "('public')";
        List<Object[]> rows = jdbc.query("SELECT *, count(*) OVER () AS total FROM community_shared_trip "
                        + "WHERE owner_id = ? AND level IN " + levels
                        + " ORDER BY content_updated_at DESC, id DESC LIMIT ? OFFSET ?",
                (rs, i) -> new Object[]{ROW.mapRow(rs, i), rs.getLong("total")}, owner, limit, offset);
        long total;
        if (rows.isEmpty()) {
            Long n = jdbc.queryForObject("SELECT count(*) FROM community_shared_trip WHERE owner_id = ? "
                    + "AND level IN " + levels, Long.class, owner);
            total = n == null ? 0 : n;
        } else {
            total = (long) rows.get(0)[1];
        }
        return new Page<>(rows.stream().map(r -> (Row) r[0]).toList(), total);
    }

    /** Dữ liệu mẫu §5: thêm nếu chưa có (theo {@code id} hoặc {@code trip_id}). */
    public void seed(Row r, Instant createdAt) {
        jdbc.update("INSERT INTO community_shared_trip (id, trip_id, owner_id, level, link_token, show_dates, show_cost, "
                        + "caption, published_at, content_updated_at, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                r.id(), r.tripId(), r.ownerId(), r.level().value(), r.linkToken(), r.showDates(), r.showCost(),
                r.caption(), ts(r.publishedAt()), ts(r.contentUpdatedAt()), ts(createdAt), ts(r.updatedAt()));
    }

    public Optional<Row> findByTrip(UUID tripId) {
        return jdbc.query("SELECT * FROM community_shared_trip WHERE trip_id = ?", ROW, tripId).stream().findFirst();
    }

    /** Khoá dòng của chuyến tới hết giao dịch. */
    public Optional<Row> lockByTrip(UUID tripId) {
        return jdbc.query("SELECT * FROM community_shared_trip WHERE trip_id = ? FOR UPDATE", ROW, tripId).stream()
                .findFirst();
    }

    /** Tạo dòng {@code private} nếu chuyến chưa có; hai request song song gặp nhau ở {@code ON CONFLICT}. */
    public void insertPrivateIfAbsent(UUID id, UUID tripId, UUID ownerId, Instant now) {
        jdbc.update("INSERT INTO community_shared_trip (id, trip_id, owner_id, level, link_token, show_dates, show_cost, "
                        + "caption, published_at, content_updated_at, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'private', NULL, false, false, NULL, NULL, ?, ?, ?) "
                        + "ON CONFLICT (trip_id) DO NOTHING",
                id, tripId, ownerId, ts(now), ts(now), ts(now));
    }

    public void update(Row r) {
        jdbc.update("UPDATE community_shared_trip SET level = ?, link_token = ?, show_dates = ?, show_cost = ?, "
                        + "caption = ?, published_at = ?, content_updated_at = ?, updated_at = ? WHERE id = ?",
                r.level().value(), r.linkToken(), r.showDates(), r.showCost(), r.caption(), ts(r.publishedAt()),
                ts(r.contentUpdatedAt()), ts(r.updatedAt()), r.id());
    }

    /** Giao cho chủ mới, về {@code private} (TASK-212). */
    public void reassign(UUID id, UUID owner, Instant now) {
        jdbc.update("UPDATE community_shared_trip SET owner_id = ?, level = 'private', link_token = NULL, "
                + "updated_at = ? WHERE id = ?", owner, ts(now), id);
    }

    /** Chuyến của chủ đang {@code link} hoặc {@code public}, mới cập nhật trước; tổng tính cùng câu lệnh. */
    public Page<ShareRef> pageShared(UUID ownerId, int limit, int offset) {
        List<Object[]> rows = jdbc.query("SELECT trip_id, id, level, count(*) OVER () AS total "
                        + "FROM community_shared_trip WHERE owner_id = ? AND level <> 'private' "
                        + "ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?",
                (rs, i) -> new Object[]{new ShareRef(rs.getObject("trip_id", UUID.class),
                        rs.getObject("id", UUID.class), ShareLevel.parse(rs.getString("level")).orElseThrow()),
                        rs.getLong("total")},
                ownerId, limit, offset);
        long total = rows.isEmpty()
                ? countShared(ownerId)
                : (long) rows.get(0)[1];
        return new Page<>(rows.stream().map(r -> (ShareRef) r[0]).toList(), total);
    }

    private long countShared(UUID ownerId) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM community_shared_trip WHERE owner_id = ? "
                + "AND level <> 'private'", Long.class, ownerId);
        return n == null ? 0 : n;
    }

    /** Link cũ hết hiệu lực: bỏ mọi quyền đã mở bằng link của chuyến. */
    public void deleteLinkAccess(UUID sharedTripId) {
        jdbc.update("DELETE FROM community_link_access WHERE shared_trip_id = ?", sharedTripId);
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    public record ShareRef(UUID tripId, UUID sharedTripId, ShareLevel level) {
    }

    public record Page<T>(List<T> items, long total) {
    }

    public record Row(UUID id, UUID tripId, UUID ownerId, ShareLevel level, String linkToken, boolean showDates,
                      boolean showCost, String caption, Instant publishedAt, Instant contentUpdatedAt,
                      Instant updatedAt) {
    }
}
