package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.application.PlaceFile;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EVAL-04 (TASK-028 §10, rule 07) — tất định, dữ liệu thật {@code data/places/ha_noi.json}: chuyến Hà Nội 2 ngày có
 * đủ 3 nơi ở, mỗi ngày 3 nơi ăn của Hà Nội, hai ngày không trùng quán khi dữ liệu đủ.
 */
class StayChoicesEvalTest {

    static final UUID HA_NOI = UUID.fromString("01900000-0000-7000-8000-000000000001");
    static List<Place> places;

    @BeforeAll
    static void load() throws Exception {
        try (InputStream in = Files.newInputStream(Path.of("data/places/ha_noi.json"))) {
            places = PlaceFile.read(in).places().stream().map(StayChoicesEvalTest::toPlace).toList();
        }
    }

    static Place toPlace(PlaceFile.Entry e) {
        UUID id = UUID.nameUUIDFromBytes(e.sourceRef().getBytes(StandardCharsets.UTF_8));
        List<Interest> tags = e.interestTags() == null ? List.of()
                : e.interestTags().stream().map(t -> Interest.valueOf(t.toUpperCase(Locale.ROOT))).toList();
        return new Place(id, HA_NOI, PlaceType.valueOf(e.type().toUpperCase(Locale.ROOT)), e.name(), null, tags,
                e.dishes(), null, null, null, null, null, null, "eval", Instant.EPOCH);
    }

    @Test
    void eval04_haNoiTwoDays_threeLodging_threeDiningPerDay_noRepeat() {
        StayChoices.Result r = StayChoices.of(List.of(HA_NOI), List.of(HA_NOI, HA_NOI), places,
                List.of(Interest.FOOD, Interest.CULTURE_HISTORY));

        assertThat(r.lodging()).hasSize(1);
        assertThat(r.lodging().get(0).choices()).hasSize(3)
                .allSatisfy(p -> assertThat(p.type()).isEqualTo(PlaceType.LODGING));
        assertThat(r.diningByDay()).hasSize(2).allSatisfy(day -> assertThat(day).hasSize(3)
                .allSatisfy(p -> assertThat(p.type()).isEqualTo(PlaceType.DINING)));
        Set<UUID> known = new HashSet<>(places.stream().map(Place::id).toList());
        assertThat(r.diningByDay().stream().flatMap(List::stream).map(Place::id)).allMatch(known::contains);
        assertThat(r.diningByDay().get(1)).doesNotContainAnyElementsOf(r.diningByDay().get(0));
    }
}
