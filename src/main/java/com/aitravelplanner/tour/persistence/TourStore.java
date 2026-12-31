package com.aitravelplanner.tour.persistence;

import com.aitravelplanner.tour.domain.Tour;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Bảng {@code tour} (V59, TASK-218). Tour đã ẩn không ra ở đây. */
@Repository
public class TourStore {

    private static final RowMapper<Tour> TOUR = (rs, i) -> new Tour(rs.getObject("id", UUID.class),
            rs.getObject("destination_id", UUID.class), rs.getString("name"), rs.getString("provider_name"),
            rs.getString("provider_url"), rs.getObject("price_amount_vnd", Long.class),
            rs.getObject("duration_minutes", Integer.class), strings(rs, "includes"), strings(rs, "excludes"),
            strings(rs, "photo_place_refs"), rs.getBoolean("is_sample"), rs.getString("source"),
            rs.getTimestamp("updated_at").toInstant());

    private final JdbcTemplate jdbc;

    public TourStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Theo thứ tự đội dự án đặt. */
    public List<Tour> ofDestination(UUID destinationId) {
        return jdbc.query("SELECT * FROM tour WHERE destination_id = ? AND NOT is_hidden ORDER BY position, id", TOUR,
                destinationId);
    }

    public Optional<Tour> find(UUID id) {
        return jdbc.query("SELECT * FROM tour WHERE id = ? AND NOT is_hidden", TOUR, id).stream().findFirst();
    }

    private static List<String> strings(ResultSet rs, String column) throws SQLException {
        return List.of((String[]) rs.getArray(column).getArray());
    }
}
