package com.aitravelplanner.place.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bảng {@code place}, {@code place_opening_period}, {@code place_closed_date} (V10, TASK-020). Câu lệnh tham gia giao
 * dịch đang mở của người gọi ({@code PlaceLoadService}).
 */
@Repository
public class PlaceStore {

    /** Một dòng {@code place} đã chuẩn hoá từ tệp. Trường thiếu là {@code null}. */
    public record Row(UUID id, UUID destinationId, String sourceRef, String type, String name, BigDecimal lat,
                      BigDecimal lng, List<String> interestTags, List<String> dishes, Integer visitMinutes,
                      String visitSource, Instant visitUpdatedAt, Long priceAmountVnd, String priceUnit,
                      String priceSource, Instant priceUpdatedAt, String providerUrl, String openingHoursStatus,
                      String openingHoursSource, Instant openingHoursUpdatedAt, String source,
                      Instant sourceUpdatedAt, String address, String category, String introductionText,
                      String introductionSourceUrl, String diningCategory, String phone) {
    }

    /** {@code open}, {@code close} là {@code null} khi {@code closed}. */
    public record Period(UUID id, UUID placeId, int dayOfWeek, boolean closed, LocalTime open, LocalTime close) {
    }

    public record ClosedDate(UUID placeId, LocalDate closedOn) {
    }

    private final JdbcTemplate jdbc;

    public PlaceStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Khoá tư vấn theo điểm đến tới hết giao dịch: hai lượt {@code load} cùng điểm đến chạy lần lượt. */
    public void lockDestination(UUID destinationId) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", Object.class,
                "place-load:" + destinationId);
    }

    /** {@code source_ref → id} của điểm đến. */
    public Map<String, UUID> idsBySourceRef(UUID destinationId) {
        Map<String, UUID> out = new HashMap<>();
        jdbc.query("SELECT source_ref, id FROM place WHERE destination_id = ?",
                rs -> {
                    out.put(rs.getString(1), rs.getObject(2, UUID.class));
                }, destinationId);
        return out;
    }

    /** {@code source_ref → id}, ở mọi điểm đến; mã không có thì không có khoá. */
    public Map<String, UUID> idsBySourceRefs(Collection<String> sourceRefs) {
        Map<String, UUID> out = new HashMap<>();
        if (!sourceRefs.isEmpty()) {
            jdbc.query("SELECT source_ref, id FROM place WHERE source_ref = ANY (?)",
                    ps -> ps.setArray(1, ps.getConnection().createArrayOf("varchar", sourceRefs.toArray())),
                    rs -> {
                        out.put(rs.getString(1), rs.getObject(2, UUID.class));
                    });
        }
        return out;
    }

    /** Trong {@code sourceRefs}, các mã đã thuộc điểm đến khác. */
    public List<String> ownedByOtherDestination(UUID destinationId, Collection<String> sourceRefs) {
        if (sourceRefs.isEmpty()) {
            return List.of();
        }
        return jdbc.query(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "SELECT source_ref FROM place WHERE destination_id <> ? AND source_ref = ANY (?) ORDER BY source_ref");
            ps.setObject(1, destinationId);
            ps.setArray(2, con.createArrayOf("varchar", sourceRefs.toArray()));
            return ps;
        }, (rs, i) -> rs.getString(1));
    }

    public int deleteByIds(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return 0;
        }
        return jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("DELETE FROM place WHERE id = ANY (?)");
            ps.setArray(1, con.createArrayOf("uuid", ids.toArray()));
            return ps;
        });
    }

    /** Thêm mới hoặc cập nhật theo {@code id}; giữ {@code created_at} của dòng cũ. */
    public void upsert(List<Row> rows, Instant now) {
        jdbc.batchUpdate("INSERT INTO place (id, destination_id, source_ref, type, name, location, interest_tags, dishes, "
                        + "visit_minutes, visit_source, visit_updated_at, price_amount_vnd, price_unit, price_source, "
                        + "price_updated_at, rating, rating_count, provider_url, opening_hours_status, "
                        + "opening_hours_source, opening_hours_updated_at, source, source_updated_at, created_at, "
                        + "updated_at, address, category, introduction_text, introduction_source_url, "
                        + "dining_category, phone) VALUES (?, ?, ?, ?, ?, "
                        + "CASE WHEN ?::float8 IS NULL THEN NULL "
                        + "ELSE ST_SetSRID(ST_MakePoint(?::float8, ?::float8), 4326)::geography END, "
                        + "?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, NULL, ?, ?, ?, ?, ?, ?, ?, ?, "
                        + "?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT (id) DO UPDATE SET type = EXCLUDED.type, name = EXCLUDED.name, "
                        + "location = EXCLUDED.location, interest_tags = EXCLUDED.interest_tags, "
                        + "dishes = EXCLUDED.dishes, visit_minutes = EXCLUDED.visit_minutes, "
                        + "visit_source = EXCLUDED.visit_source, visit_updated_at = EXCLUDED.visit_updated_at, "
                        + "price_amount_vnd = EXCLUDED.price_amount_vnd, price_unit = EXCLUDED.price_unit, "
                        + "price_source = EXCLUDED.price_source, price_updated_at = EXCLUDED.price_updated_at, "
                        + "rating = NULL, rating_count = NULL, provider_url = EXCLUDED.provider_url, "
                        + "opening_hours_status = EXCLUDED.opening_hours_status, "
                        + "opening_hours_source = EXCLUDED.opening_hours_source, "
                        + "opening_hours_updated_at = EXCLUDED.opening_hours_updated_at, source = EXCLUDED.source, "
                        + "source_updated_at = EXCLUDED.source_updated_at, updated_at = EXCLUDED.updated_at, "
                        + "address = EXCLUDED.address, category = EXCLUDED.category, "
                        + "introduction_text = EXCLUDED.introduction_text, "
                        + "introduction_source_url = EXCLUDED.introduction_source_url, "
                        + "dining_category = EXCLUDED.dining_category, phone = EXCLUDED.phone, retired_at = NULL",
                rows, 500, (ps, r) -> {
                    Connection con = ps.getConnection();
                    int i = 1;
                    ps.setObject(i++, r.id());
                    ps.setObject(i++, r.destinationId());
                    ps.setString(i++, r.sourceRef());
                    ps.setString(i++, r.type());
                    ps.setString(i++, r.name());
                    setDouble(ps, i++, r.lat());
                    setDouble(ps, i++, r.lng());
                    setDouble(ps, i++, r.lat());
                    ps.setArray(i++, con.createArrayOf("varchar", r.interestTags().toArray()));
                    ps.setArray(i++, r.dishes() == null ? null : textArray(con, r.dishes()));
                    setInt(ps, i++, r.visitMinutes());
                    ps.setString(i++, r.visitSource());
                    setInstant(ps, i++, r.visitUpdatedAt());
                    setLong(ps, i++, r.priceAmountVnd());
                    ps.setString(i++, r.priceUnit());
                    ps.setString(i++, r.priceSource());
                    setInstant(ps, i++, r.priceUpdatedAt());
                    ps.setString(i++, r.providerUrl());
                    ps.setString(i++, r.openingHoursStatus());
                    ps.setString(i++, r.openingHoursSource());
                    setInstant(ps, i++, r.openingHoursUpdatedAt());
                    ps.setString(i++, r.source());
                    setInstant(ps, i++, r.sourceUpdatedAt());
                    ps.setTimestamp(i++, Timestamp.from(now));
                    ps.setTimestamp(i++, Timestamp.from(now));
                    ps.setString(i++, r.address());
                    ps.setString(i++, r.category());
                    ps.setString(i++, r.introductionText());
                    ps.setString(i++, r.introductionSourceUrl());
                    ps.setString(i++, r.diningCategory());
                    ps.setString(i, r.phone());
                });
    }

    /** Xoá giờ mở cửa và ngày đóng cửa của các địa điểm (trước khi ghi lại); địa điểm đã ẩn giữ của mình (TASK-029). */
    public void deleteHoursOf(Collection<UUID> placeIds) {
        if (placeIds.isEmpty()) {
            return;
        }
        for (String table : List.of("place_opening_period", "place_closed_date")) {
            jdbc.update(con -> {
                PreparedStatement ps = con.prepareStatement("DELETE FROM " + table + " WHERE place_id = ANY (?)");
                ps.setArray(1, con.createArrayOf("uuid", placeIds.toArray()));
                return ps;
            });
        }
    }

    /** Ẩn các địa điểm; địa điểm đã ẩn giữ thời điểm ẩn cũ (TASK-029 FR-T029-1). */
    public int retire(Collection<UUID> ids, Instant now) {
        if (ids.isEmpty()) {
            return 0;
        }
        return jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "UPDATE place SET retired_at = COALESCE(retired_at, ?) WHERE id = ANY (?)");
            ps.setTimestamp(1, Timestamp.from(now));
            ps.setArray(2, con.createArrayOf("uuid", ids.toArray()));
            return ps;
        });
    }

    public void insertPeriods(List<Period> periods) {
        jdbc.batchUpdate("INSERT INTO place_opening_period (id, place_id, day_of_week, is_closed, open_time, close_time) "
                + "VALUES (?, ?, ?, ?, ?, ?)", periods, 500, (ps, p) -> {
                    ps.setObject(1, p.id());
                    ps.setObject(2, p.placeId());
                    ps.setShort(3, (short) p.dayOfWeek());
                    ps.setBoolean(4, p.closed());
                    ps.setTime(5, p.open() == null ? null : Time.valueOf(p.open()));
                    ps.setTime(6, p.close() == null ? null : Time.valueOf(p.close()));
                });
    }

    public void insertClosedDates(List<ClosedDate> dates) {
        jdbc.batchUpdate("INSERT INTO place_closed_date (place_id, closed_on) VALUES (?, ?)", dates, 500,
                (ps, d) -> {
                    ps.setObject(1, d.placeId());
                    ps.setDate(2, Date.valueOf(d.closedOn()));
                });
    }

    /** Một dòng {@code place} đọc ra (TASK-021). Toạ độ {@code null} khi không định vị được. */
    public record StoredPlace(UUID id, UUID destinationId, String type, String name, Double lat, Double lng,
                              List<String> interestTags, List<String> dishes, Integer visitMinutes,
                              String visitSource, Instant visitUpdatedAt, Long priceAmountVnd, String priceUnit,
                              String priceSource, Instant priceUpdatedAt, java.math.BigDecimal rating,
                              Integer ratingCount, String providerUrl, String openingHoursStatus,
                              String openingHoursSource, Instant openingHoursUpdatedAt, String source,
                              Instant sourceUpdatedAt, String address, String category,
                              String introductionText, String introductionSourceUrl, String diningCategory,
                              String phone) {
    }

    /** Địa điểm chưa ẩn của điểm đến — một câu truy vấn. */
    public List<StoredPlace> placesOf(UUID destinationId) {
        return query("destination_id = ? AND retired_at IS NULL", ps -> ps.setObject(1, destinationId));
    }

    /** Mọi địa điểm của điểm đến, kể cả đã ẩn (TASK-029) — một câu truy vấn. */
    public List<StoredPlace> placesIncludingRetiredOf(UUID destinationId) {
        return query("destination_id = ?", ps -> ps.setObject(1, destinationId));
    }

    /** Địa điểm chưa ẩn theo id, ở mọi điểm đến — một câu truy vấn (BUG-017). */
    public List<StoredPlace> activeByIds(Collection<UUID> placeIds) {
        return query("id = ANY (?) AND retired_at IS NULL", ps -> setIds(ps, placeIds));
    }

    /** Các điểm đến có ít nhất một địa điểm trong {@code placeIds}, kể cả đã ẩn. */
    public List<UUID> destinationsHolding(Collection<UUID> placeIds) {
        return jdbc.query("SELECT DISTINCT destination_id FROM place WHERE id = ANY (?)",
                ps -> setIds(ps, placeIds),
                (rs, i) -> rs.getObject(1, UUID.class));
    }

    private List<StoredPlace> query(String condition, PreparedStatementSetter args) {
        return jdbc.query("SELECT id, destination_id, type, name, ST_Y(location::geometry) AS lat, "
                + "ST_X(location::geometry) AS lng, interest_tags, dishes, visit_minutes, visit_source, "
                + "visit_updated_at, price_amount_vnd, price_unit, price_source, price_updated_at, rating, rating_count, "
                + "provider_url, opening_hours_status, opening_hours_source, opening_hours_updated_at, source, "
                + "source_updated_at, address, category, introduction_text, introduction_source_url, "
                + "dining_category, phone FROM place WHERE " + condition + " ORDER BY id", args,
                (rs, i) -> new StoredPlace(
                rs.getObject("id", UUID.class), rs.getObject("destination_id", UUID.class), rs.getString("type"),
                rs.getString("name"), rs.getObject("lat", Double.class), rs.getObject("lng", Double.class),
                strings(rs.getArray("interest_tags")), nullableStrings(rs.getArray("dishes")),
                rs.getObject("visit_minutes", Integer.class), rs.getString("visit_source"),
                instant(rs.getTimestamp("visit_updated_at")), rs.getObject("price_amount_vnd", Long.class),
                rs.getString("price_unit"), rs.getString("price_source"), instant(rs.getTimestamp("price_updated_at")),
                rs.getBigDecimal("rating"), rs.getObject("rating_count", Integer.class), rs.getString("provider_url"),
                rs.getString("opening_hours_status"), rs.getString("opening_hours_source"),
                instant(rs.getTimestamp("opening_hours_updated_at")), rs.getString("source"),
                instant(rs.getTimestamp("source_updated_at")), rs.getString("address"), rs.getString("category"),
                rs.getString("introduction_text"), rs.getString("introduction_source_url"),
                rs.getString("dining_category"), rs.getString("phone")));
    }

    /** Giờ mở cửa của mọi địa điểm thuộc điểm đến — một câu truy vấn. */
    public List<Period> periodsOf(UUID destinationId) {
        return periods("x.destination_id = ?", ps -> ps.setObject(1, destinationId));
    }

    /** Giờ mở cửa của các địa điểm theo id — một câu truy vấn (BUG-017). */
    public List<Period> periodsOfPlaces(Collection<UUID> placeIds) {
        return periods("x.id = ANY (?)", ps -> setIds(ps, placeIds));
    }

    private List<Period> periods(String condition, PreparedStatementSetter args) {
        return jdbc.query("SELECT p.id, p.place_id, p.day_of_week, p.is_closed, p.open_time, p.close_time "
                + "FROM place_opening_period p JOIN place x ON x.id = p.place_id WHERE " + condition
                + " ORDER BY p.place_id, p.day_of_week, p.open_time", args, (rs, i) -> new Period(
                rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getShort(3), rs.getBoolean(4),
                rs.getObject(5, LocalTime.class), rs.getObject(6, LocalTime.class)));
    }

    /** Ngày đóng cửa của mọi địa điểm thuộc điểm đến — một câu truy vấn. */
    public List<ClosedDate> closedDatesOf(UUID destinationId) {
        return closedDates("x.destination_id = ?", ps -> ps.setObject(1, destinationId));
    }

    /** Ngày đóng cửa của các địa điểm theo id — một câu truy vấn (BUG-017). */
    public List<ClosedDate> closedDatesOfPlaces(Collection<UUID> placeIds) {
        return closedDates("x.id = ANY (?)", ps -> setIds(ps, placeIds));
    }

    private static void setIds(PreparedStatement ps, Collection<UUID> ids) throws SQLException {
        ps.setArray(1, ps.getConnection().createArrayOf("uuid", ids.toArray()));
    }

    private List<ClosedDate> closedDates(String condition, PreparedStatementSetter args) {
        return jdbc.query("SELECT c.place_id, c.closed_on FROM place_closed_date c JOIN place x ON x.id = c.place_id "
                + "WHERE " + condition + " ORDER BY c.place_id, c.closed_on", args, (rs, i) -> new ClosedDate(
                rs.getObject(1, UUID.class), rs.getObject(2, LocalDate.class)));
    }

    private static List<String> strings(Array array) throws SQLException {
        List<String> out = nullableStrings(array);
        return out == null ? List.of() : out;
    }

    private static List<String> nullableStrings(Array array) throws SQLException {
        if (array == null) {
            return null;
        }
        Object[] values = (Object[]) array.getArray();
        List<String> out = new java.util.ArrayList<>(values.length);
        for (Object v : values) {
            out.add((String) v);
        }
        return List.copyOf(out);
    }

    private static Instant instant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static Array textArray(Connection con, List<String> values) throws SQLException {
        return con.createArrayOf("text", values.toArray());
    }

    private static void setDouble(PreparedStatement ps, int i, BigDecimal v) throws SQLException {
        if (v == null) {
            ps.setNull(i, Types.DOUBLE);
        } else {
            ps.setDouble(i, v.doubleValue());
        }
    }

    private static void setInt(PreparedStatement ps, int i, Integer v) throws SQLException {
        if (v == null) {
            ps.setNull(i, Types.INTEGER);
        } else {
            ps.setInt(i, v);
        }
    }

    private static void setLong(PreparedStatement ps, int i, Long v) throws SQLException {
        if (v == null) {
            ps.setNull(i, Types.BIGINT);
        } else {
            ps.setLong(i, v);
        }
    }

    private static void setInstant(PreparedStatement ps, int i, Instant v) throws SQLException {
        if (v == null) {
            ps.setNull(i, Types.TIMESTAMP_WITH_TIMEZONE);
        } else {
            ps.setTimestamp(i, Timestamp.from(v));
        }
    }
}
