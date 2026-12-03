package com.aitravelplanner.itinerary.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aitravelplanner.integrations.placedata.ExternalPlace;
import com.aitravelplanner.itinerary.domain.VisitDurationCsv;
import com.aitravelplanner.support.WebLayerTest;
import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** AC-F34.5, F34.7: nạp thời lượng có nguồn; lỗi một dòng ⇒ không nạp dòng nào; nạp lại OSM không mất số đã xác minh. */
@WebLayerTest
class VisitDurationImportIT {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 7);
    private static final String HEADER = "place_id,visit_minutes,source_type,source_url,verified_at,verified_by\n";

    @Autowired
    VisitDurationImportService service;

    @Autowired
    PlaceService placeService;

    @Autowired
    JdbcTemplate jdbc;

    private String destination;
    private String placeA;
    private String placeB;

    @BeforeEach
    void seed() {
        destination = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO destination (id, code, name, timezone, sort_order) "
                + "VALUES (CAST(? AS uuid), 'TMP_SEED', 'Nhập tay', 'Asia/Ho_Chi_Minh', 999)", destination);
        placeA = insertPlace("A");
        placeB = insertPlace("B");
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM place WHERE destination_id = CAST(? AS uuid)", destination);
        jdbc.update("DELETE FROM destination WHERE id = CAST(? AS uuid)", destination);
    }

    private String insertPlace(String name) {
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO place (id, destination_id, name, type, latitude, longitude, status, data_source, "
                + "source_ref, created_at, updated_at) VALUES (CAST(? AS uuid), CAST(? AS uuid), ?, 'ATTRACTION', 10.0, "
                + "106.0, 'ACTIVE', 'osm', ?, now(), now())", id, destination, name, "node/" + name);
        return id;
    }

    private Integer minutes(String placeId) {
        return jdbc.queryForObject("SELECT avg_visit_minutes FROM place WHERE id = CAST(? AS uuid)", Integer.class, placeId);
    }

    private String status(String placeId) {
        return jdbc.queryForObject("SELECT visit_duration_status FROM place WHERE id = CAST(? AS uuid)", String.class,
                placeId);
    }

    @Test
    void validFile_setsVerifiedDurationWithSource() {
        int updated = service.importFile(new StringReader(HEADER
                + placeA + ",60,official_tourism,https://dulich.example.vn/a,2026-10-01,Sang\n"), TODAY);

        assertThat(updated).isEqualTo(1);
        assertThat(minutes(placeA)).isEqualTo(60);
        assertThat(status(placeA)).isEqualTo("VERIFIED");
        assertThat(jdbc.queryForMap("SELECT visit_duration_source_type t, visit_duration_source_url u, "
                + "visit_duration_verified_by b, visit_duration_verified_at IS NOT NULL a FROM place "
                + "WHERE id = CAST(? AS uuid)", placeA))
                .containsEntry("t", "official_tourism")
                .containsEntry("u", "https://dulich.example.vn/a")
                .containsEntry("b", "Sang")
                .containsEntry("a", true);
    }

    @Test
    void oneBadLine_changesNothing() {
        assertThatThrownBy(() -> service.importFile(new StringReader(HEADER
                + placeA + ",60,admin_verified,,2026-10-01,Sang\n"
                + placeB + ",60,gemini,,2026-10-01,Sang\n"), TODAY))
                .isInstanceOf(VisitDurationCsv.InvalidFileException.class);

        assertThat(minutes(placeA)).isNull();
        assertThat(status(placeA)).isEqualTo("UNKNOWN");
    }

    @Test
    void unknownPlace_changesNothing() {
        assertThatThrownBy(() -> service.importFile(new StringReader(HEADER
                + placeA + ",60,admin_verified,,2026-10-01,Sang\n"
                + UUID.randomUUID() + ",60,admin_verified,,2026-10-01,Sang\n"), TODAY))
                .isInstanceOf(VisitDurationCsv.InvalidFileException.class)
                .hasMessageContaining("unknown place_id");

        assertThat(minutes(placeA)).isNull();
    }

    @Test
    void export_listsOnlyPlacesStillMissingAVerifiedDuration_readyToFillAndImport() throws Exception {
        service.importFile(new StringReader(HEADER + placeA + ",60,admin_verified,,2026-10-01,Sang\n"), TODAY);
        StringWriter out = new StringWriter();

        int exported = service.exportMissing(out, UUID.fromString(destination));

        assertThat(exported).isEqualTo(1);
        assertThat(out.toString()).contains(placeB).doesNotContain(placeA).startsWith("﻿place_id,");
        String filled = out.toString().replace(",,,,,\n", ",45,admin_verified,,2026-10-01,Sang\n");
        assertThat(service.importFile(new StringReader(filled), TODAY)).isEqualTo(1);
        assertThat(minutes(placeB)).isEqualTo(45);
    }

    @Test
    void reSyncFromOsm_keepsVerifiedDuration() {
        service.importFile(new StringReader(HEADER + placeA + ",60,admin_verified,,2026-10-01,Sang\n"), TODAY);

        placeService.upsertExternal(UUID.fromString(destination), "osm", List.of(new ExternalPlace("node/A", "A mới",
                "ATTRACTION", "museum", null, new BigDecimal("10.000000"), new BigDecimal("106.000000"), null, null, null,
                null, null, 1, null, null)));

        assertThat(minutes(placeA)).isEqualTo(60);
        assertThat(status(placeA)).isEqualTo("VERIFIED");
    }
}
