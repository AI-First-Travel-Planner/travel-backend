package com.aitravelplanner.routing.persistence;

import com.aitravelplanner.common.domain.TransportMode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Bảng {@code intercity_leg} (V15, TASK-035 §5b). Không có dòng = thiếu dữ liệu. */
@Repository
public class IntercityLegStore {

    /** Một dòng của bảng. */
    public record Row(UUID fromDestinationId, UUID toDestinationId, TransportMode mode, int durationMinutes,
                      Integer distanceMeters, String sourceName, String sourceUrl, String note, Instant updatedAt) {
    }

    private final JdbcTemplate jdbc;

    public IntercityLegStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Mọi dòng của {@code mode} giữa các điểm đến trong {@code destinationIds} (hai đầu đều thuộc tập). */
    public List<Row> find(TransportMode mode, Collection<UUID> destinationIds) {
        if (destinationIds.isEmpty()) {
            return List.of();
        }
        UUID[] ids = destinationIds.toArray(UUID[]::new);
        return jdbc.query("""
                        SELECT from_destination_id, to_destination_id, transport_mode, duration_minutes,
                               distance_meters, source_name, source_url, note, updated_at
                        FROM intercity_leg
                        WHERE transport_mode = ? AND from_destination_id = ANY (?) AND to_destination_id = ANY (?)""",
                (rs, i) -> new Row(rs.getObject("from_destination_id", UUID.class),
                        rs.getObject("to_destination_id", UUID.class),
                        TransportMode.parse(rs.getString("transport_mode")).orElseThrow(),
                        rs.getInt("duration_minutes"),
                        (Integer) rs.getObject("distance_meters"),
                        rs.getString("source_name"), rs.getString("source_url"), rs.getString("note"),
                        rs.getTimestamp("updated_at").toInstant()),
                mode.value(), ids, ids);
    }

    /** Thay toàn bộ bảng bằng {@code rows}. Gọi trong giao dịch của người gọi. */
    public int[] replaceAll(List<Row> rows) {
        int deleted = jdbc.update("DELETE FROM intercity_leg");
        for (Row r : rows) {
            jdbc.update("""
                            INSERT INTO intercity_leg (from_destination_id, to_destination_id, transport_mode,
                                                       duration_minutes, distance_meters, source_name, source_url,
                                                       note, updated_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    r.fromDestinationId(), r.toDestinationId(), r.mode().value(), r.durationMinutes(),
                    r.distanceMeters(), r.sourceName(), r.sourceUrl(), r.note(), Timestamp.from(r.updatedAt()));
        }
        return new int[]{deleted, rows.size()};
    }
}
