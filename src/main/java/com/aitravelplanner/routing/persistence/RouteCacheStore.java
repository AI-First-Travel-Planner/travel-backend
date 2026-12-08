package com.aitravelplanner.routing.persistence;

import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Bảng {@code route_cache} (V13, TASK-030 §5b). */
@Repository
public class RouteCacheStore {

    /** Một dòng lưu đệm; toạ độ để phát hiện địa điểm đã đổi vị trí. */
    public record Entry(double fromLat, double fromLng, double toLat, double toLng, RouteResult result) {
    }

    private final JdbcTemplate jdbc;

    public RouteCacheStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Entry> find(UUID fromPlaceId, UUID toPlaceId, RouteProfile profile, String dataVersion) {
        List<Entry> rows = jdbc.query("""
                        SELECT from_lat, from_lng, to_lat, to_lng, status, duration_seconds, distance_meters,
                               encoded_polyline
                        FROM route_cache
                        WHERE from_place_id = ? AND to_place_id = ? AND profile = ? AND data_version = ?""",
                (rs, i) -> {
                    RouteResult.Status status = RouteResult.Status.fromValue(rs.getString("status"));
                    RouteResult result = status == RouteResult.Status.NO_ROUTE ? RouteResult.noRoute()
                            : RouteResult.available(rs.getInt("duration_seconds"), rs.getInt("distance_meters"),
                            rs.getString("encoded_polyline"));
                    return new Entry(rs.getDouble("from_lat"), rs.getDouble("from_lng"), rs.getDouble("to_lat"),
                            rs.getDouble("to_lng"), result);
                },
                fromPlaceId, toPlaceId, profile.value(), dataVersion);
        return rows.stream().findFirst();
    }

    /** Ghi hoặc ghi đè (hai job cùng cặp không lỗi; toạ độ đổi thì thay dòng cũ). */
    public void save(UUID fromPlaceId, UUID toPlaceId, RouteProfile profile, String dataVersion, Entry entry,
                     Instant now) {
        RouteResult r = entry.result();
        jdbc.update("""
                        INSERT INTO route_cache (from_place_id, to_place_id, profile, data_version, from_lat, from_lng,
                                                 to_lat, to_lng, status, duration_seconds, distance_meters,
                                                 encoded_polyline, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT (from_place_id, to_place_id, profile, data_version) DO UPDATE SET
                            from_lat = EXCLUDED.from_lat, from_lng = EXCLUDED.from_lng, to_lat = EXCLUDED.to_lat,
                            to_lng = EXCLUDED.to_lng, status = EXCLUDED.status,
                            duration_seconds = EXCLUDED.duration_seconds, distance_meters = EXCLUDED.distance_meters,
                            encoded_polyline = EXCLUDED.encoded_polyline, created_at = EXCLUDED.created_at""",
                fromPlaceId, toPlaceId, profile.value(), dataVersion, entry.fromLat(), entry.fromLng(),
                entry.toLat(), entry.toLng(), r.status().value(), r.seconds(), r.meters(), r.polyline5(),
                Timestamp.from(now));
    }
}
