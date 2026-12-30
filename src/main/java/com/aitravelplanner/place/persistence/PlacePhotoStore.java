package com.aitravelplanner.place.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Bảng {@code place_photo} (TASK-115 §5b). */
@Repository
public class PlacePhotoStore {

    public record Row(UUID placeId, int position, String publicId, int width, int height, String author,
                      String license, String licenseUrl, String sourceUrl) {
    }

    /**
     * Ảnh ngoài kho, chưa có giấy phép (TASK-180). {@code url} là link gốc chưa có tham số cỡ; {@code width},
     * {@code height} là cỡ bản lớn.
     */
    public record ExternalRow(UUID placeId, String url, int width, int height, String source, String sourceUrl) {
    }

    private final JdbcTemplate jdbc;

    public PlacePhotoStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Ảnh của mọi địa điểm một điểm đến, theo địa điểm rồi thứ tự. */
    public List<Row> photosOf(UUID destinationId) {
        return jdbc.query("SELECT f.place_id, f.position, f.public_id, f.width, f.height, f.author, f.license, "
                + "f.license_url, f.source_url FROM place_photo f JOIN place p ON p.id = f.place_id "
                + "WHERE p.destination_id = ? ORDER BY f.place_id, f.position", (rs, i) -> new Row(
                rs.getObject("place_id", UUID.class), rs.getInt("position"), rs.getString("public_id"),
                rs.getInt("width"), rs.getInt("height"), rs.getString("author"), rs.getString("license"),
                rs.getString("license_url"), rs.getString("source_url")), destinationId);
    }

    /** Ảnh ngoài kho của quán ăn, chỗ ở ở một điểm đến; điểm tham quan không dùng loại ảnh này (CR-020). */
    public List<ExternalRow> externalPhotosOf(UUID destinationId) {
        return jdbc.query("SELECT f.place_id, f.url, f.width, f.height, f.source, f.source_url "
                + "FROM place_external_photo f JOIN place p ON p.id = f.place_id "
                + "WHERE p.destination_id = ? AND p.type IN ('dining', 'lodging')", (rs, i) -> new ExternalRow(
                rs.getObject("place_id", UUID.class), rs.getString("url"), rs.getInt("width"), rs.getInt("height"),
                rs.getString("source"), rs.getString("source_url")), destinationId);
    }

    /** Thay toàn bộ ảnh của một điểm đến. Gọi trong giao dịch. */
    public void replace(UUID destinationId, List<Row> rows) {
        jdbc.update("DELETE FROM place_photo f USING place p WHERE p.id = f.place_id AND p.destination_id = ?",
                destinationId);
        jdbc.batchUpdate("INSERT INTO place_photo (place_id, position, public_id, width, height, author, license, "
                + "license_url, source_url) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", rows, 500, PlacePhotoStore::bind);
    }

    private static void bind(PreparedStatement ps, Row r) throws SQLException {
        ps.setObject(1, r.placeId());
        ps.setInt(2, r.position());
        ps.setString(3, r.publicId());
        ps.setInt(4, r.width());
        ps.setInt(5, r.height());
        ps.setString(6, r.author());
        ps.setString(7, r.license());
        ps.setString(8, r.licenseUrl());
        ps.setString(9, r.sourceUrl());
    }

    /** Mã ảnh trong {@code publicIds} còn địa điểm dùng, ở mọi điểm đến. */
    public Set<String> inUse(Collection<String> publicIds) {
        if (publicIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.query(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "SELECT DISTINCT public_id FROM place_photo WHERE public_id = ANY (?)");
            ps.setArray(1, con.createArrayOf("varchar", publicIds.toArray()));
            return ps;
        }, (rs, i) -> rs.getString(1)));
    }
}
