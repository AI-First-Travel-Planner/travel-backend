package com.aitravelplanner.community.persistence;

import com.aitravelplanner.community.application.CheckInAccess;
import com.aitravelplanner.community.domain.CheckInVisibility;
import com.aitravelplanner.community.domain.FourRatings;
import com.aitravelplanner.community.persistence.SharedTripRepository.Page;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Bảng {@code community_check_in}, {@code community_check_in_photo} (V47, TASK-187; {@code trip_id} V61, TASK-220). Tham gia giao dịch đang mở. */
@Repository
public class CheckInRepository {

    static final RowMapper<Row> ROW = mapper("");

    private static final String[] COLUMNS = {"id", "owner_id", "place_id", "destination_id", "story", "rating_food",
            "rating_price", "rating_space", "rating_service", "cost_vnd", "visibility", "is_verified", "visited_on",
            "version", "created_at", "updated_at", "trip_id"};

    private final NamedParameterJdbcTemplate named;

    public CheckInRepository(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /** Đọc các cột tên có tiền tố {@code prefix}, để dùng chung câu lệnh với bảng khác ({@link #columns}). */
    static RowMapper<Row> mapper(String prefix) {
        return (rs, i) -> new Row(
                rs.getObject(prefix + "id", UUID.class),
                rs.getObject(prefix + "owner_id", UUID.class),
                rs.getObject(prefix + "place_id", UUID.class),
                rs.getObject(prefix + "destination_id", UUID.class),
                rs.getString(prefix + "story"),
                new FourRatings(rs.getObject(prefix + "rating_food", Integer.class),
                        rs.getObject(prefix + "rating_price", Integer.class),
                        rs.getObject(prefix + "rating_space", Integer.class),
                        rs.getObject(prefix + "rating_service", Integer.class)),
                rs.getObject(prefix + "cost_vnd", Long.class),
                CheckInVisibility.parse(rs.getString(prefix + "visibility")).orElseThrow(),
                rs.getBoolean(prefix + "is_verified"),
                rs.getObject(prefix + "visited_on", LocalDate.class),
                rs.getInt(prefix + "version"),
                rs.getTimestamp(prefix + "created_at").toInstant(),
                rs.getTimestamp(prefix + "updated_at").toInstant(),
                rs.getObject(prefix + "trip_id", UUID.class));
    }

    /** Danh sách cột của {@code alias} đặt tên lại với {@code prefix}. */
    static String columns(String alias, String prefix) {
        List<String> out = new ArrayList<>();
        for (String c : COLUMNS) {
            out.add(alias + "." + c + " AS " + prefix + c);
        }
        return String.join(", ", out);
    }

    /** Các lần đăng của một người chạy lần lượt, giữ tới hết giao dịch: giới hạn mỗi ngày không vượt khi đăng song song. */
    public void lockAuthor(UUID owner) {
        named.query("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))",
                new MapSqlParameterSource("key", "community-check-in:" + owner), rs -> { });
    }

    public int countSince(UUID owner, Instant since) {
        Integer n = named.queryForObject("SELECT count(*) FROM community_check_in WHERE owner_id = :owner "
                        + "AND created_at >= :since",
                new MapSqlParameterSource("owner", owner).addValue("since", Timestamp.from(since)), Integer.class);
        return n == null ? 0 : n;
    }

    public void insert(Row r) {
        named.update("INSERT INTO community_check_in (id, owner_id, place_id, destination_id, story, rating_food, "
                + "rating_price, rating_space, rating_service, cost_vnd, visibility, is_verified, visited_on, version, "
                + "created_at, updated_at, trip_id) VALUES (:id, :owner, :place, :destination, :story, :food, :price, :space, "
                + ":service, :cost, :visibility, :verified, :visitedOn, :version, :createdAt, :updatedAt, "
                + ":trip)", params(r));
    }

    /** Ghi phần sửa được; nơi, ngày ghé, đã xác thực, lúc đăng không đổi. */
    public void update(Row r) {
        named.update("UPDATE community_check_in SET story = :story, rating_food = :food, rating_price = :price, "
                + "rating_space = :space, rating_service = :service, cost_vnd = :cost, visibility = :visibility, "
                + "version = :version, updated_at = :updatedAt, trip_id = :trip WHERE id = :id", params(r));
    }

    /** Xoá cứng; ảnh của bài, thích, bình luận, lưu, ẩn xoá theo khoá ngoại. */
    public void delete(UUID id) {
        named.update("DELETE FROM community_check_in WHERE id = :id", new MapSqlParameterSource("id", id));
    }

    /** Khoá bài của {@code owner} tới hết giao dịch; của người khác ⇒ rỗng. */
    public Optional<Row> lockOwned(UUID id, UUID owner) {
        return named.query("SELECT * FROM community_check_in WHERE id = :id AND owner_id = :owner FOR UPDATE",
                new MapSqlParameterSource("id", id).addValue("owner", owner), ROW).stream().findFirst();
    }

    /** Chuyến bài đang gắn, chưa khoá; bài không có, của người khác hoặc chưa gắn ⇒ rỗng. */
    public Optional<UUID> tripOf(UUID id, UUID owner) {
        return named.queryForList("SELECT trip_id FROM community_check_in WHERE id = :id AND owner_id = :owner "
                        + "AND trip_id IS NOT NULL",
                new MapSqlParameterSource("id", id).addValue("owner", owner), UUID.class).stream().findFirst();
    }

    /** Một trang ảnh của các bài gắn chuyến, ngày ghé gần nhất trước; {@code canOpen} theo quyền xem bài. */
    public Page<TripPhoto> pageOfTrip(UUID trip, UUID viewer, int limit, int offset) {
        MapSqlParameterSource p = new MapSqlParameterSource("trip", trip).addValue("viewer", viewer)
                .addValue("limit", limit).addValue("offset", offset);
        String from = " FROM community_check_in ci JOIN community_check_in_photo ph ON ph.check_in_id = ci.id "
                + "WHERE ci.trip_id = :trip";
        List<TripPhoto> items = named.query("SELECT ci.*, ph.media_id, " + CheckInAccess.visibleSql("ci")
                        + " AS can_open" + from + " ORDER BY ci.visited_on DESC, ci.created_at DESC, ci.id DESC, "
                        + "ph.position LIMIT :limit OFFSET :offset", p,
                (rs, i) -> new TripPhoto(ROW.mapRow(rs, i), rs.getObject("media_id", UUID.class),
                        rs.getBoolean("can_open")));
        Long total = named.queryForObject("SELECT count(*)" + from, p, Long.class);
        return new Page<>(items, total == null ? 0 : total);
    }

    /** @param canOpen người xem mở được bài */
    public record TripPhoto(Row post, UUID mediaId, boolean canOpen) {
    }

    /** Bài {@code viewer} xem được ({@link CheckInAccess#visibleSql}). */
    public Optional<Row> findVisible(UUID id, UUID viewer) {
        return named.query("SELECT ci.* FROM community_check_in ci WHERE ci.id = :id AND "
                        + CheckInAccess.visibleSql("ci"),
                new MapSqlParameterSource("id", id).addValue("viewer", viewer), ROW).stream().findFirst();
    }

    /** Dòng trong {@code ids} mà {@code viewer} được xem, không theo thứ tự. */
    public List<Row> findVisible(Collection<UUID> ids, UUID viewer) {
        return named.query("SELECT ci.* FROM community_check_in ci WHERE ci.id = ANY (CAST(:ids AS uuid[])) AND "
                        + CheckInAccess.visibleSql("ci"),
                new MapSqlParameterSource("viewer", viewer)
                        .addValue("ids", ids.stream().map(UUID::toString).toArray(String[]::new)), ROW);
    }

    /** Bài của {@code owner} mà {@code viewer} xem được, mới đăng trước; tổng tính cùng câu lệnh. */
    public Page<Row> pageByOwner(UUID owner, UUID viewer, int limit, int offset) {
        MapSqlParameterSource p = new MapSqlParameterSource("owner", owner).addValue("viewer", viewer)
                .addValue("limit", limit).addValue("offset", offset);
        String from = " FROM community_check_in ci WHERE ci.owner_id = :owner AND " + CheckInAccess.visibleSql("ci");
        List<Object[]> rows = named.query("SELECT ci.*, count(*) OVER () AS total" + from
                        + " ORDER BY ci.created_at DESC, ci.id DESC LIMIT :limit OFFSET :offset", p,
                (rs, i) -> new Object[]{ROW.mapRow(rs, i), rs.getLong("total")});
        long total;
        if (rows.isEmpty()) {
            Long n = named.queryForObject("SELECT count(*)" + from, p, Long.class);
            total = n == null ? 0 : n;
        } else {
            total = (long) rows.get(0)[1];
        }
        return new Page<>(rows.stream().map(r -> (Row) r[0]).toList(), total);
    }

    /** Ảnh của các bài theo thứ tự hiện, một truy vấn; bài không có ⇒ không có khoá. */
    public Map<UUID, List<UUID>> photosOf(Collection<UUID> checkInIds) {
        Map<UUID, List<UUID>> out = new HashMap<>();
        if (checkInIds.isEmpty()) {
            return out;
        }
        named.query("SELECT check_in_id, media_id FROM community_check_in_photo WHERE check_in_id = ANY "
                        + "(CAST(:ids AS uuid[])) ORDER BY check_in_id, position", ids(checkInIds),
                rs -> {
                    out.computeIfAbsent(rs.getObject("check_in_id", UUID.class), k -> new ArrayList<>())
                            .add(rs.getObject("media_id", UUID.class));
                });
        return out;
    }

    /** Thay cả danh sách ảnh của bài. */
    public void replacePhotos(UUID checkInId, List<UUID> mediaIds) {
        named.update("DELETE FROM community_check_in_photo WHERE check_in_id = :id",
                new MapSqlParameterSource("id", checkInId));
        MapSqlParameterSource[] rows = new MapSqlParameterSource[mediaIds.size()];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = new MapSqlParameterSource("id", checkInId).addValue("position", i + 1)
                    .addValue("media", mediaIds.get(i));
        }
        named.batchUpdate("INSERT INTO community_check_in_photo (check_in_id, position, media_id) "
                + "VALUES (:id, :position, :media)", rows);
    }

    /** Ảnh trong {@code mediaIds} đang ở một bài. */
    public Set<UUID> photosAmong(Collection<UUID> mediaIds) {
        if (mediaIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(named.queryForList("SELECT media_id FROM community_check_in_photo "
                + "WHERE media_id = ANY (CAST(:ids AS uuid[]))", ids(mediaIds), UUID.class));
    }

    private static MapSqlParameterSource ids(Collection<UUID> ids) {
        return new MapSqlParameterSource("ids", ids.stream().map(UUID::toString).toArray(String[]::new));
    }

    private static MapSqlParameterSource params(Row r) {
        return new MapSqlParameterSource("id", r.id()).addValue("owner", r.ownerId()).addValue("place", r.placeId())
                .addValue("destination", r.destinationId()).addValue("story", r.story(), Types.VARCHAR)
                .addValue("food", r.ratings().food(), Types.SMALLINT)
                .addValue("price", r.ratings().price(), Types.SMALLINT)
                .addValue("space", r.ratings().space(), Types.SMALLINT)
                .addValue("service", r.ratings().service(), Types.SMALLINT)
                .addValue("cost", r.costVnd(), Types.BIGINT).addValue("visibility", r.visibility().value())
                .addValue("verified", r.isVerified()).addValue("visitedOn", r.visitedOn())
                .addValue("version", r.version()).addValue("createdAt", Timestamp.from(r.createdAt()))
                .addValue("updatedAt", Timestamp.from(r.updatedAt())).addValue("trip", r.tripId(), Types.OTHER);
    }

    /** {@code ratings} không {@code null}; không chấm mặt nào ⇒ {@link FourRatings#NONE}. */
    public record Row(UUID id, UUID ownerId, UUID placeId, UUID destinationId, String story, FourRatings ratings,
                      Long costVnd, CheckInVisibility visibility, boolean isVerified, LocalDate visitedOn, int version,
                      Instant createdAt, Instant updatedAt, UUID tripId) {

        /** Cùng bài, gắn chuyến khác ({@code null} ⇒ gỡ), {@code version} tăng 1. */
        public Row withTrip(UUID trip, Instant now) {
            return new Row(id, ownerId, placeId, destinationId, story, ratings, costVnd, visibility, isVerified,
                    visitedOn, version + 1, createdAt, now, trip);
        }

        /** Chỉ id: lời kể không vào nhật ký. */
        @Override
        public String toString() {
            return "Row[id=" + id + "]";
        }
    }
}
