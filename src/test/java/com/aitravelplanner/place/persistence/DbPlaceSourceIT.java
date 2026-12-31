package com.aitravelplanner.place.persistence;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.application.PlaceFile;
import com.aitravelplanner.place.application.PlaceLoadService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PriceUnit;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** TASK-021 · AC-T021-1, AC-T021-3 — {@link DbPlaceSource} đọc lại dữ liệu đã nạp. */
@WebLayerTest
class DbPlaceSourceIT {

    static final UUID HA_NOI = UUID.fromString("01900000-0000-7000-8000-000000000001");
    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");

    @Autowired
    PlaceLoadService loader;

    @Autowired
    PlaceStore store;

    @Autowired
    JdbcTemplate jdbc;

    Map<String, Place> bySourceRef;

    static PlaceFile sample() throws Exception {
        try (InputStream in = DbPlaceSourceIT.class.getResourceAsStream("/places/ha_noi-sample.json")) {
            return PlaceFile.read(in);
        }
    }

    @BeforeEach
    void load() throws Exception {
        loader.load(sample());
        Map<UUID, String> refs = jdbc.query("SELECT id, source_ref FROM place", (rs, i) ->
                Map.entry(rs.getObject(1, UUID.class), rs.getString(2))).stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        bySourceRef = new DbPlaceSource(store).placesOf(HA_NOI).stream()
                .collect(Collectors.toMap(p -> refs.get(p.id()), Function.identity()));
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM place");
    }

    @Test
    void fullPlace_allFieldsBack() {
        Place p = bySourceRef.get("osm:way/23164428");
        assertThat(p.destinationId()).isEqualTo(HA_NOI);
        assertThat(p.type()).isEqualTo(Place.PlaceType.ATTRACTION);
        assertThat(p.name()).isEqualTo("Văn Miếu – Quốc Tử Giám");
        assertThat(p.coordinates().lat()).isEqualByComparingTo(new BigDecimal("21.0293"));
        assertThat(p.coordinates().lng()).isEqualByComparingTo(new BigDecimal("105.8355"));
        assertThat(p.interestTags()).containsExactly(Interest.CULTURE_HISTORY, Interest.PHOTOGRAPHY);
        assertThat(p.dishes()).isNull();
        assertThat(p.openingHours().status()).isEqualTo(DataStatus.KNOWN);
        assertThat(p.openingHours().weekly()).hasSize(7).allSatisfy(d -> {
            assertThat(d.closed()).isFalse();
            assertThat(d.periods()).containsExactly(new Place.Period(LocalTime.of(8, 0), LocalTime.of(17, 0)));
        });
        assertThat(p.openingHours().closedDates()).containsExactly(LocalDate.of(2027, 1, 29));
        assertThat(p.openingHours().source()).isEqualTo("nhập tay");
        assertThat(p.openingHours().updatedAt()).isEqualTo(Instant.parse("2026-12-02T00:00:00Z"));
        assertThat(p.visitDuration()).isEqualTo(new Place.VisitDuration(90, DataStatus.KNOWN, "nhập tay", null));
        assertThat(p.price()).isEqualTo(new Place.PlacePrice(70000L, DataStatus.KNOWN, PriceUnit.PER_PERSON, true,
                "nhập tay", Instant.parse("2026-12-02T00:00:00Z")));
        assertThat(p.rating()).isNull();
        assertThat(p.ratingCount()).isNull();
        assertThat(p.providerUrl()).isEqualTo("https://vanmieu.gov.vn/");
        assertThat(p.source()).isEqualTo("OSM");
        assertThat(p.updatedAt()).isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
    }

    @Test
    void missingFields_nullAndUnknown_neverZero() {
        Place p = bySourceRef.get("osm:node/1001");
        assertThat(p.openingHours().status()).isEqualTo(DataStatus.UNKNOWN);
        assertThat(p.openingHours().weekly()).isNull();
        assertThat(p.openingHours().source()).isNull();
        assertThat(p.visitDuration()).isEqualTo(new Place.VisitDuration(null, DataStatus.UNKNOWN, null, null));
        assertThat(p.price()).isEqualTo(new Place.PlacePrice(null, DataStatus.UNKNOWN, PriceUnit.PER_PERSON, true,
                null, null));
        assertThat(p.providerUrl()).isNull();
        assertThat(p.updatedAt()).isNull();

        Place lodging = bySourceRef.get("osm:relation/2002");
        assertThat(lodging.coordinates()).isNull();
        assertThat(lodging.price().unit()).isEqualTo(PriceUnit.PER_ROOM_NIGHT);
        assertThat(lodging.price().amountVnd()).isEqualTo(800000L);
        assertThat(lodging.interestTags()).isEmpty();
    }

    @Test
    void closedDay_multiplePeriods_overnight() {
        Place p = bySourceRef.get("manual:bia-hoi-ta-hien");
        assertThat(p.dishes()).containsExactly("bia hơi", "nem chua rán");
        List<Place.DayHours> w = p.openingHours().weekly();
        assertThat(w.get(0)).isEqualTo(new Place.DayHours(1, true, List.of()));
        assertThat(w.get(1).periods()).containsExactly(new Place.Period(LocalTime.of(17, 0), LocalTime.of(1, 0)));
        assertThat(w.get(5).periods()).containsExactly(
                new Place.Period(LocalTime.of(10, 0), LocalTime.of(14, 0)),
                new Place.Period(LocalTime.of(17, 0), LocalTime.of(2, 0)));
        assertThat(p.openingHours().closedDates()).isEmpty();
    }

    /** TASK-029 TC-07 — địa điểm đã ẩn: không có trong {@code placesOf}, đủ dữ liệu trong {@code placesIncludingRetiredOf}. */
    @Test
    void tc07_retiredPlace_hiddenFromPlacesOf_keptWhenIncludingRetired() {
        UUID taHien = bySourceRef.get("manual:bia-hoi-ta-hien").id();
        jdbc.update("UPDATE place SET retired_at = now() WHERE id = ?", taHien);
        DbPlaceSource source = new DbPlaceSource(store);

        assertThat(source.placesOf(HA_NOI)).hasSize(3).extracting(Place::id).doesNotContain(taHien);
        List<Place> all = source.placesIncludingRetiredOf(HA_NOI);
        assertThat(all).hasSize(4);
        Place retired = all.stream().filter(p -> p.id().equals(taHien)).findFirst().orElseThrow();
        assertThat(retired).isEqualTo(bySourceRef.get("manual:bia-hoi-ta-hien"));
    }

    /** TASK-191 §6.3 — theo id: chỉ đọc điểm đến có nơi cần tìm, không có thì không đọc danh sách nào. */
    @Test
    void byIds_readsOnlyTheirDestination() {
        PlaceStore counted = spy(new PlaceStore(jdbc));
        DbPlaceSource source = new DbPlaceSource(counted);
        UUID taHien = bySourceRef.get("manual:bia-hoi-ta-hien").id();
        jdbc.update("UPDATE place SET retired_at = now() WHERE id = ?", taHien);

        assertThat(source.placesIncludingRetired(List.of(taHien), List.of(HA_NOI, DA_NANG))).extracting(Place::id)
                .containsExactly(taHien);
        assertThat(source.placesIncludingRetired(List.of(UUID.randomUUID()), List.of(HA_NOI, DA_NANG))).isEmpty();
        verify(counted, times(1)).placesIncludingRetiredOf(any());
    }

    /** BUG-017 — theo id: đủ dữ liệu như đọc cả điểm đến, bỏ nơi đã ẩn, không nạp danh sách của điểm đến nào. */
    @Test
    void bug017_activeByIds_sameData_withoutReadingWholeDestination() {
        PlaceStore counted = spy(new PlaceStore(jdbc));
        DbPlaceSource source = new DbPlaceSource(counted);
        Place vanMieu = bySourceRef.get("osm:way/23164428");
        Place taHien = bySourceRef.get("manual:bia-hoi-ta-hien");
        List<UUID> all = List.of(HA_NOI, DA_NANG);

        assertThat(source.activePlaces(List.of(vanMieu.id(), taHien.id(), UUID.randomUUID()), all))
                .containsExactlyInAnyOrder(vanMieu, taHien);
        assertThat(source.activePlaces(List.of(vanMieu.id()), List.of(DA_NANG))).isEmpty();
        assertThat(source.activePlaces(List.of(), all)).isEmpty();

        jdbc.update("UPDATE place SET retired_at = now() WHERE id = ?", taHien.id());
        assertThat(source.activePlaces(List.of(vanMieu.id(), taHien.id()), all)).containsExactly(vanMieu);
        verify(counted, never()).placesOf(any());
        verify(counted, never()).periodsOf(any());
        verify(counted, never()).closedDatesOf(any());
    }

    @Test
    void destinationNotLoaded_empty() {
        assertThat(new DbPlaceSource(store).placesOf(DA_NANG)).isEmpty();
    }

    @Test
    void queryCount_doesNotGrowWithPlaces() {
        PlaceStore counted = spy(new PlaceStore(jdbc));
        assertThat(new DbPlaceSource(counted).placesOf(HA_NOI)).hasSize(4);
        verify(counted, times(1)).placesOf(any());
        verify(counted, times(1)).periodsOf(any());
        verify(counted, times(1)).closedDatesOf(any());
    }
}
