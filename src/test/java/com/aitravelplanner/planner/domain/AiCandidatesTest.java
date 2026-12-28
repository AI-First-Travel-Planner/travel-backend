package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.Place.VisitDuration;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Chọn địa điểm gửi AI (TASK-158 §10 TC-01 → 06). */
class AiCandidatesTest {

    static final UUID A = new UUID(1, 1);
    static final UUID B = new UUID(1, 2);
    static final String TEAM = "nhập tay";
    static final String BY_TYPE = "ước tính theo loại địa điểm";

    static Place place(UUID destination, int id, String durationSource, String rating, Integer ratingCount,
                       Interest... tags) {
        return new Place(new UUID(2, destination.getLeastSignificantBits() * 1000 + id), destination,
                PlaceType.ATTRACTION, "Nơi " + id, null, List.of(tags), List.of(), null,
                new VisitDuration(durationSource == null ? null : 60,
                        durationSource == null ? DataStatus.UNKNOWN : DataStatus.KNOWN, durationSource, null),
                null, rating == null ? null : new BigDecimal(rating), ratingCount, null, "x", null);
    }

    static List<Place> many(UUID destination, int from, int count, String source, String rating) {
        List<Place> out = new ArrayList<>();
        for (int i = from; i < from + count; i++) {
            out.add(place(destination, i, source, rating, 10));
        }
        return out;
    }

    static List<UUID> days(UUID destination, int n) {
        return Collections.nCopies(n, destination);
    }

    static Set<UUID> select(List<Place> places, List<UUID> days, Interest... interests) {
        return AiCandidates.select(places, days, List.of(interests));
    }

    @Test
    void tc01_overLimit_sends60() {
        assertThat(select(many(A, 1, 70, BY_TYPE, "4.5"), days(A, 3))).hasSize(60);
        assertThat(select(many(A, 1, 60, BY_TYPE, "4.5"), days(A, 3))).hasSize(60);
    }

    @Test
    void tc02_longStay_limitIs12PerDay() {
        assertThat(select(many(A, 1, 200, BY_TYPE, "4.5"), days(A, 10))).hasSize(120);
    }

    @Test
    void tc03_teamDurationWithoutRating_isKept() {
        List<Place> known = many(A, 1, 10, TEAM, null);
        List<Place> all = new ArrayList<>(many(A, 100, 60, BY_TYPE, "4.9"));
        all.addAll(known);

        assertThat(select(all, days(A, 3))).hasSize(60).containsAll(known.stream().map(Place::id).toList());
    }

    @Test
    void tc04_sameSource_interestsThenRatingThenCountThenId() {
        List<Place> fill = many(A, 1, 59, TEAM, null);
        Place two = place(A, 900, BY_TYPE, "3.0", 1, Interest.NATURE, Interest.BEACH);
        Place one = place(A, 800, BY_TYPE, "4.9", 900, Interest.NATURE, Interest.SHOPPING);
        assertLastSlot(fill, two, one, Interest.NATURE, Interest.BEACH);
        assertLastSlot(fill, place(A, 900, BY_TYPE, "4.6", 1), place(A, 800, BY_TYPE, "4.5", 900));
        assertLastSlot(fill, place(A, 900, BY_TYPE, "4.5", 1), place(A, 800, BY_TYPE, null, null));
        assertLastSlot(fill, place(A, 900, BY_TYPE, "4.5", 900), place(A, 800, BY_TYPE, "4.5", 1));
        assertLastSlot(fill, place(A, 800, BY_TYPE, "4.5", 9), place(A, 900, BY_TYPE, "4.5", 9));
    }

    /** 59 chỗ đã có {@code fill}; chỗ cuối thuộc {@code winner}, bất kể thứ tự đầu vào. */
    static void assertLastSlot(List<Place> fill, Place winner, Place loser, Interest... interests) {
        for (List<Place> pair : List.of(List.of(winner, loser), List.of(loser, winner))) {
            assertThat(select(Stream.concat(pair.stream(), fill.stream()).toList(), days(A, 1), interests))
                    .hasSize(60).contains(winner.id()).doesNotContain(loser.id());
        }
    }

    @Test
    void tc05_unknownDuration_isDroppedFirst() {
        List<Place> all = new ArrayList<>(List.of(place(A, 1, null, "5.0", 9999)));
        all.addAll(many(A, 100, 60, BY_TYPE, null));

        assertThat(select(all, days(A, 3))).hasSize(60).doesNotContain(all.get(0).id());
        assertThat(select(all.subList(0, 60), days(A, 3))).contains(all.get(0).id());
    }

    @Test
    void tc06_limitIsPerDestination() {
        List<Place> all = new ArrayList<>(many(A, 1, 90, BY_TYPE, "4.5"));
        all.addAll(many(B, 1, 20, BY_TYPE, "3.0"));

        Set<UUID> sent = select(all, List.of(A, A, B));

        assertThat(all).filteredOn(p -> sent.contains(p.id()) && p.destinationId().equals(A)).hasSize(60);
        assertThat(all).filteredOn(p -> sent.contains(p.id()) && p.destinationId().equals(B)).hasSize(20);
    }
}
