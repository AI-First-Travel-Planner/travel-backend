package com.aitravelplanner.place.persistence;

import com.aitravelplanner.place.api.dto.PlaceDetailResponse;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-180 · AC-T180-2..5 — ảnh ngoài kho cho quán ăn, chỗ ở, điểm tham quan (CR-020 §8). */
@WebLayerTest
class ExternalPlacePhotoIT {

    static final UUID DA_LAT = UUID.fromString("01900000-0000-7000-8000-000000000004");
    static final String URL = "https://lh3.googleusercontent.com/grass-cs/mau-anh";
    static final String MAPS = "https://www.google.com/maps?cid=123";

    @Autowired
    PlaceStore store;

    @Autowired
    PlacePhotoStore photos;

    @Autowired
    JdbcTemplate jdbc;

    UUID dining;
    UUID lodging;
    UUID attraction;

    @BeforeEach
    void seed() {
        dining = place("dining");
        lodging = place("lodging");
        attraction = place("attraction");
        List.of(dining, lodging, attraction).forEach(id -> external(id, URL, "Google Maps", MAPS));
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM place");
    }

    private UUID place(String type) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO place (id, destination_id, source_ref, type, name, price_unit, opening_hours_status, "
                + "source, created_at, updated_at) VALUES (?, ?, ?, ?, ?, 'per_person', 'unknown', 'test', now(), now())",
                id, DA_LAT, "manual:" + id, type, "Nơi " + type);
        return id;
    }

    private void external(UUID id, String url, String source, String sourceUrl) {
        jdbc.update("INSERT INTO place_external_photo (place_id, url, width, height, source, source_url) "
                + "VALUES (?, ?, 1200, 1600, ?, ?)", id, url, source, sourceUrl);
    }

    private Place read(UUID id) {
        return new DbPlaceSource(store, photos::photosOf, photos::externalPhotosOf, p -> "https://kho/" + p,
                p -> "https://kho/t/" + p).placesOf(DA_LAT).stream()
                .filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void diningAndLodging_showSourceNameAndLink_withoutLicense() {
        for (UUID id : List.of(dining, lodging)) {
            PlaceDetailResponse d = PlaceDetailResponse.from(read(id));
            assertThat(d.photos()).singleElement().satisfies(f -> {
                assertThat(f.url()).isEqualTo(URL + "=s1600");
                assertThat(f.width()).isEqualTo(1200);
                assertThat(f.height()).isEqualTo(1600);
                assertThat(f.author()).isEqualTo("Google Maps");
                assertThat(f.license()).isNull();
                assertThat(f.licenseUrl()).isNull();
                assertThat(f.sourceUrl()).isEqualTo(MAPS);
            });
            assertThat(d.place().coverPhoto().url()).isEqualTo(URL + "=w320-h320-c");
            assertThat(d.place().coverPhoto().width()).isEqualTo(320);
            assertThat(d.place().coverPhoto().author()).isEqualTo("Google Maps");
        }
    }

    @Test
    void attraction_usesExternalPhoto() {
        assertThat(read(attraction).photos()).singleElement()
                .satisfies(f -> assertThat(f.url()).isEqualTo(URL + "=s1600"));
    }

    @Test
    void storedPhoto_winsOverExternal() {
        jdbc.update("INSERT INTO place_photo (place_id, position, public_id, width, height, author, license) "
                + "VALUES (?, 0, 'anh-kho', 1920, 1080, 'Tác giả', 'CC BY 4.0')", dining);
        assertThat(read(dining).photos()).singleElement()
                .satisfies(f -> assertThat(f.url()).isEqualTo("https://kho/anh-kho"));
    }

    /** BUG-017 — đọc theo id có cùng ảnh như đọc cả điểm đến, không lẫn ảnh của nơi khác. */
    @Test
    void bug017_activePlaces_samePhotos() {
        jdbc.update("INSERT INTO place_photo (place_id, position, public_id, width, height, author, license) "
                + "VALUES (?, 0, 'anh-kho', 1920, 1080, 'Tác giả', 'CC BY 4.0')", dining);
        DbPlaceSource source = new DbPlaceSource(store, photos::photosOf, photos::externalPhotosOf,
                p -> "https://kho/" + p, p -> "https://kho/t/" + p);

        assertThat(source.activePlaces(List.of(dining, lodging), List.of(DA_LAT)))
                .containsExactlyInAnyOrder(read(dining), read(lodging));
    }

    @Test
    void table_rejectsOtherHostOtherSourceAndMissingLink() {
        UUID id = place("dining");
        assertThatThrownBy(() -> external(id, "https://example.com/a", "Google Maps", MAPS))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> external(id, URL, "CC BY 4.0", MAPS))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> external(id, URL, "Google Maps", null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
