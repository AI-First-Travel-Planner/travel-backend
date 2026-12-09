package com.aitravelplanner.routing.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-036 §10 TC-08 — tra bảng chặng liên tỉnh theo phương tiện, có chiều. */
@WebLayerTest
class IntercityLegLookupIT {

    static final UUID HN = UUID.fromString("01900000-0000-7000-8000-000000000001");
    static final UUID DN = UUID.fromString("01900000-0000-7000-8000-000000000002");

    @Autowired
    IntercityLegLookup lookup;

    @Autowired
    JdbcTemplate jdbc;

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM intercity_leg");
    }

    @Test
    void tc08_findsRowOfModeAndDirection_only() {
        jdbc.update("""
                INSERT INTO intercity_leg (from_destination_id, to_destination_id, transport_mode, duration_minutes,
                                           distance_meters, source_name, updated_at)
                VALUES (?, ?, 'plane', 80, NULL, 'Hãng bay', now()), (?, ?, 'train', 923, 791000, 'Đường sắt', now())""",
                HN, DN, HN, DN);

        var plane = lookup.find(TransportMode.PLANE, List.of(HN, DN));
        assertThat(plane).containsOnlyKeys(new IntercityLegLookup.Pair(HN, DN));
        var leg = plane.get(new IntercityLegLookup.Pair(HN, DN));
        assertThat(leg.durationMinutes()).isEqualTo(80);
        assertThat(leg.distanceMeters()).isNull();
        assertThat(leg.sourceName()).isEqualTo("Hãng bay");
        assertThat(lookup.find(TransportMode.COACH, List.of(HN, DN))).isEmpty();
    }
}
