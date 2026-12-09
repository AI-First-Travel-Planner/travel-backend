package com.aitravelplanner.routing.application;

import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-035 §10 TC-15, TC-16 — nạp bảng chặng liên tỉnh vào Postgres thật; tệp thật trong repo hợp lệ. */
@WebLayerTest
class IntercityLegLoadIT {

    @Autowired
    IntercityLegLoadService service;

    @Autowired
    JdbcTemplate jdbc;

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM intercity_leg");
    }

    static IntercityLegFile parse(String legs) throws Exception {
        String json = "{\"checkedOn\":\"2026-12-09\",\"representativePoints\":[],\"legs\":[" + legs + "]}";
        return IntercityLegFile.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    static String leg(String from, String to, String mode, int minutes) {
        return "{\"from\":\"" + from + "\",\"to\":\"" + to + "\",\"mode\":\"" + mode + "\",\"durationMinutes\":"
                + minutes + ",\"sourceName\":\"Nguồn\",\"sourceUrl\":null,\"note\":null}";
    }

    List<String> rows() {
        return jdbc.queryForList("""
                SELECT f.code || '>' || t.code || '>' || l.transport_mode || '=' || l.duration_minutes
                FROM intercity_leg l JOIN destination f ON f.id = l.from_destination_id
                     JOIN destination t ON t.id = l.to_destination_id ORDER BY 1""", String.class);
    }

    @Test
    void tc15_tableMatchesFileAfterEachLoad() throws Exception {
        service.load(parse(String.join(",", leg("ha_noi", "da_nang", "plane", 85),
                leg("da_nang", "ha_noi", "plane", 85), leg("ha_noi", "da_nang", "train", 923))));
        assertThat(rows()).containsExactly("da_nang>ha_noi>plane=85", "ha_noi>da_nang>plane=85",
                "ha_noi>da_nang>train=923");

        IntercityLegLoadService.LoadResult r = service.load(parse(String.join(",",
                leg("ha_noi", "da_nang", "plane", 80), leg("ha_noi", "da_nang", "train", 923))));
        assertThat(rows()).containsExactly("ha_noi>da_nang>plane=80", "ha_noi>da_nang>train=923");
        assertThat(r.deleted()).isEqualTo(3);
    }

    @Test
    void tc16_invalidFileWritesNothing() throws Exception {
        service.load(parse(leg("ha_noi", "da_nang", "plane", 85)));
        String[] bad = {
                leg("ha_noi", "hue", "plane", 85),
                leg("ha_noi", "ha_noi", "plane", 85),
                leg("ha_noi", "da_nang", "plane", 0),
                leg("ha_noi", "da_nang", "motorbike", 30),
                leg("ha_noi", "da_nang", "plane", 85) + "," + leg("ha_noi", "da_nang", "plane", 90)};
        for (String b : bad) {
            IntercityLegFile f = parse(b);
            assertThat(service.validate(f)).isNotEmpty();
            assertThatThrownBy(() -> service.load(f))
                    .isInstanceOf(IntercityLegLoadService.LoadRejectedException.class);
            assertThat(rows()).containsExactly("ha_noi>da_nang>plane=85");
        }
    }

    @Test
    void repositoryDataFileIsValid() throws Exception {
        try (InputStream in = Files.newInputStream(Path.of("data/intercity/intercity-legs.json"))) {
            assertThat(service.validate(IntercityLegFile.read(in))).isEmpty();
        }
    }
}
