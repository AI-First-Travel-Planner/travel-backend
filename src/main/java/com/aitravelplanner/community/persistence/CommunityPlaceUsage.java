package com.aitravelplanner.community.persistence;

import com.aitravelplanner.place.application.PlaceUsagePort;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Địa điểm có đánh giá ({@code community_review}, TASK-064) được lưu ({@code community_saved_place}, TASK-061)
 * hoặc có bài check-in ({@code community_check_in}, TASK-187) đang được dùng: nạp lại dữ liệu bỏ nơi đó thì ẩn, không xoá — khoá ngoại {@code ON DELETE CASCADE} sẽ xoá luôn đánh
 * giá, mục đã lưu của người dùng. Một truy vấn cho cả lô id.
 */
@Component
public class CommunityPlaceUsage implements PlaceUsagePort {

    private final NamedParameterJdbcTemplate named;

    public CommunityPlaceUsage(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    @Override
    public Set<UUID> inUse(Collection<UUID> placeIds) {
        if (placeIds.isEmpty()) {
            return Set.of();
        }
        MapSqlParameterSource p = new MapSqlParameterSource("ids",
                placeIds.stream().map(UUID::toString).toArray(String[]::new));
        return new HashSet<>(named.queryForList("SELECT place_id FROM community_review "
                + "WHERE place_id = ANY (CAST(:ids AS uuid[])) UNION SELECT place_id FROM community_saved_place "
                + "WHERE place_id = ANY (CAST(:ids AS uuid[])) UNION SELECT place_id FROM community_check_in "
                + "WHERE place_id = ANY (CAST(:ids AS uuid[]))", p, UUID.class));
    }
}
