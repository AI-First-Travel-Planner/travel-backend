package com.aitravelplanner.trip.persistence;

import com.aitravelplanner.trip.domain.DestinationPhoto;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Bảng {@code destination_photo} (TASK-174 §5b). */
@Repository
public class DestinationPhotoStore {

    private final JdbcTemplate jdbc;

    public DestinationPhotoStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Ảnh theo điểm đến, đúng thứ tự; điểm đến chưa có ảnh ⇒ không có khoá. */
    public Map<UUID, List<DestinationPhoto>> all() {
        Map<UUID, List<DestinationPhoto>> out = new LinkedHashMap<>();
        jdbc.query("SELECT destination_id, public_id, width, height, author, license, license_url, source_url "
                + "FROM destination_photo ORDER BY destination_id, position", rs -> {
            out.computeIfAbsent(rs.getObject("destination_id", UUID.class), k -> new ArrayList<>())
                    .add(new DestinationPhoto(rs.getString("public_id"), rs.getInt("width"), rs.getInt("height"),
                            rs.getString("author"), rs.getString("license"), rs.getString("license_url"),
                            rs.getString("source_url")));
        });
        return out;
    }

    /** Khoá bảng tới hết giao dịch để hai lượt nạp không ghi xen nhau; người đọc không bị chặn. */
    public void lock() {
        jdbc.execute("LOCK TABLE destination_photo IN SHARE ROW EXCLUSIVE MODE");
    }

    /** Thay toàn bộ ảnh của mọi điểm đến. Gọi trong giao dịch. */
    public void replaceAll(Map<UUID, List<DestinationPhoto>> photos) {
        jdbc.update("DELETE FROM destination_photo");
        photos.forEach((destinationId, list) -> {
            for (int i = 0; i < list.size(); i++) {
                DestinationPhoto p = list.get(i);
                jdbc.update("INSERT INTO destination_photo (destination_id, position, public_id, width, height, author, "
                                + "license, license_url, source_url) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        destinationId, i, p.publicId(), p.width(), p.height(), p.author(), p.license(),
                        p.licenseUrl(), p.sourceUrl());
            }
        });
    }
}
