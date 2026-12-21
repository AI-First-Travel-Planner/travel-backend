package com.aitravelplanner.itinerary.domain;

import com.aitravelplanner.itinerary.domain.ItineraryReorder.DayInput;
import com.aitravelplanner.itinerary.domain.ItineraryReorder.DayResult;
import com.aitravelplanner.itinerary.domain.ItineraryReorder.DayStatus;
import com.aitravelplanner.itinerary.domain.ItineraryReorder.LegMinutes;
import com.aitravelplanner.itinerary.domain.ItineraryReorder.Minutes;
import com.aitravelplanner.itinerary.domain.ItineraryReorder.Outcome;
import com.aitravelplanner.itinerary.domain.ItineraryReorder.Placed;
import com.aitravelplanner.itinerary.domain.ItineraryReorder.Result;
import com.aitravelplanner.itinerary.domain.ItineraryReorder.SkipReason;
import com.aitravelplanner.itinerary.domain.ItineraryReorder.Stop;
import com.aitravelplanner.itinerary.domain.ItineraryReorder.StoredLeg;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.Coordinates;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.DayHours;
import com.aitravelplanner.place.domain.Place.OpeningHours;
import com.aitravelplanner.place.domain.Place.Period;
import com.aitravelplanner.place.domain.Place.PlaceType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * TASK-071 §10 TC-01 → TC-08 — sắp lại thứ tự trong ngày cho bớt thời gian đi đường. Địa điểm nằm trên một đường thẳng
 * theo kinh độ, vị trí 0..5; chặng giả = 5 phút cho mỗi bước vị trí.
 */
class ItineraryReorderTest {

    static final UUID DESTINATION = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final LocalDate TODAY = LocalDate.of(2026, 12, 21);
    static final LocalDate TOMORROW = TODAY.plusDays(1);

    final Map<UUID, Integer> position = new HashMap<>();
    final Place p0 = place(0, "07:00", "22:00");
    final Place p1 = place(1, "07:00", "22:00");
    final Place p2 = place(2, "07:00", "22:00");
    final Place p3 = place(3, "07:00", "22:00");
    final Place p4 = place(4, "07:00", "22:00");
    final Place p5 = place(5, "07:00", "22:00");

    /** 5 phút mỗi bước vị trí. */
    final LegMinutes legs = (from, to) -> 5 * Math.abs(position.get(from.id()) - position.get(to.id()));

    Place place(int pos, String open, String close) {
        UUID id = UUID.randomUUID();
        position.put(id, pos);
        return withHours(id, pos, open, close);
    }

    Place withHours(UUID id, int pos, String open, String close) {
        List<DayHours> weekly = IntStream.rangeClosed(1, 7)
                .mapToObj(d -> new DayHours(d, false,
                        List.of(new Period(LocalTime.parse(open), LocalTime.parse(close)))))
                .toList();
        return new Place(id, DESTINATION, PlaceType.ATTRACTION, "Nơi " + pos,
                new Coordinates(new BigDecimal("16.0"), new BigDecimal("108.20").add(new BigDecimal("0.01").multiply(
                        BigDecimal.valueOf(pos)))),
                List.of(), List.of(), new OpeningHours(DataStatus.KNOWN, weekly, List.of(), "test", null),
                null, null, null, null, null, "test", null);
    }

    static Place withoutCoordinates(Place p) {
        return new Place(p.id(), p.destinationId(), p.type(), p.name(), null, p.interestTags(), p.dishes(),
                p.openingHours(), p.visitDuration(), p.price(), p.rating(), p.ratingCount(), p.providerUrl(),
                p.source(), p.updatedAt());
    }

    static Stop stop(Place place, String start, String end) {
        return new Stop(UUID.randomUUID(), LocalTime.parse(start), LocalTime.parse(end), place, false);
    }

    static Stop held(Place place, String start, String end) {
        return new Stop(UUID.randomUUID(), LocalTime.parse(start), LocalTime.parse(end), place, true);
    }

    /** Chặng đã lưu giữa các hoạt động liền kề, theo thứ tự {@code minutes}. */
    static List<StoredLeg> stored(List<Stop> stops, Integer... minutes) {
        List<StoredLeg> out = new ArrayList<>();
        for (int k = 1; k < stops.size(); k++) {
            out.add(new StoredLeg(stops.get(k - 1).activityId(), stops.get(k).activityId(), minutes[k - 1]));
        }
        return out;
    }

    static DayInput day(LocalDate date, List<Stop> stops, List<StoredLeg> legs) {
        return new DayInput(date, (int) (date.toEpochDay() - TODAY.toEpochDay()) + 1, false, stops, legs);
    }

    Result run(DayInput... days) {
        return ItineraryReorder.optimize(List.of(days), TODAY, legs);
    }

    static Placed placed(Stop s, String start, String end) {
        return new Placed(s.activityId(), LocalTime.parse(start), LocalTime.parse(end), s.start(), s.held());
    }

    @Test
    void tc01_detour_reordered_timesKeepWaits_lessTravel() {
        Stop a = stop(p0, "08:00", "09:00");
        Stop c = stop(p2, "09:10", "10:10");
        Stop b = stop(p1, "10:20", "11:20");
        List<Stop> stops = List.of(a, c, b);

        Result r = run(day(TOMORROW, stops, stored(stops, 10, 5)));

        DayResult d = r.days().get(0);
        assertThat(d.status()).isEqualTo(DayStatus.CHANGED);
        assertThat(d.skipReason()).isNull();
        assertThat(d.travelMinutes()).isEqualTo(new Minutes(15, 10));
        assertThat(d.activities()).containsExactly(
                placed(a, "08:00", "09:00"),
                placed(b, "09:05", "10:05"),
                placed(c, "10:15", "11:15"));
        assertThat(r.outcome()).isEqualTo(Outcome.IMPROVED);
        assertThat(r.travelMinutes()).isEqualTo(new Minutes(15, 10));
    }

    @Test
    void tc02_heldActivityKeepsTime_segmentsReorderedSeparately() {
        Stop a = stop(p0, "08:00", "09:00");
        Stop c = stop(p2, "09:10", "09:40");
        Stop b = stop(p1, "09:50", "10:20");
        Stop d = held(p3, "11:00", "12:00");
        Stop f = stop(p5, "12:30", "13:30");
        Stop e = stop(p4, "13:40", "14:40");
        List<Stop> stops = List.of(a, c, b, d, f, e);

        Result r = run(day(TOMORROW, stops, stored(stops, 10, 5, 10, 10, 5)));

        DayResult out = r.days().get(0);
        assertThat(out.status()).isEqualTo(DayStatus.CHANGED);
        assertThat(out.travelMinutes()).isEqualTo(new Minutes(40, 25));
        assertThat(out.activities()).containsExactly(
                placed(a, "08:00", "09:00"),
                placed(b, "09:05", "09:35"),
                placed(c, "09:45", "10:15"),
                placed(d, "11:00", "12:00"),
                placed(e, "12:25", "13:25"),
                placed(f, "13:35", "14:35"));
        assertThat(out.activities().get(3).held()).isTrue();
    }

    @Test
    void tc03_newOrderOutsideKnownOpeningHours_keepsSegment() {
        Place closesEarly = withHours(p2.id(), 2, "07:00", "10:30");
        Stop a = stop(p0, "08:00", "09:00");
        Stop c = stop(closesEarly, "09:10", "10:10");
        Stop b = stop(p1, "10:20", "11:20");
        List<Stop> stops = List.of(a, c, b);

        Result r = run(day(TOMORROW, stops, stored(stops, 10, 5)));

        DayResult d = r.days().get(0);
        assertThat(d.status()).isEqualTo(DayStatus.UNCHANGED);
        assertThat(d.travelMinutes()).isEqualTo(new Minutes(15, 15));
        assertThat(d.activities()).isEmpty();
        assertThat(r.outcome()).isEqualTo(Outcome.NO_IMPROVEMENT);
    }

    @Test
    void tc04_endsAfterNextHeldActivity_keepsSegment() {
        Stop a = stop(p0, "08:00", "09:00");
        Stop c = stop(p2, "08:30", "09:30");
        Stop b = stop(p1, "09:35", "10:35");
        Stop d = held(p3, "10:40", "11:00");
        List<Stop> stops = List.of(a, c, b, d);

        DayResult out = run(day(TOMORROW, stops, stored(stops, 10, 5, 5))).days().get(0);

        assertThat(out.status()).isEqualTo(DayStatus.UNCHANGED);
        assertThat(out.travelMinutes()).isEqualTo(new Minutes(20, 20));
    }

    @Test
    void tc04_endsAfter2100_keepsSegment() {
        Stop a = stop(p0, "19:00", "20:00");
        Stop c = stop(p2, "19:30", "20:30");
        Stop b = stop(p1, "20:35", "20:55");
        List<Stop> stops = List.of(a, c, b);

        DayResult out = run(day(TOMORROW, stops, stored(stops, 10, 5))).days().get(0);

        assertThat(out.status()).isEqualTo(DayStatus.UNCHANGED);
    }

    @Test
    void tc04_arrivesLateAtNextHeldActivity_keepsSegment() {
        Stop a = stop(p0, "08:00", "09:00");
        Stop c = stop(p2, "09:10", "10:00");
        Stop b = stop(p1, "10:05", "10:20");
        Stop d = held(p5, "10:25", "11:00");
        List<Stop> stops = List.of(a, c, b, d);

        DayResult out = run(day(TOMORROW, stops, stored(stops, 30, 30, 5))).days().get(0);

        assertThat(out.status()).isEqualTo(DayStatus.UNCHANGED);
        assertThat(out.travelMinutes()).isEqualTo(new Minutes(65, 65));
    }

    @Test
    void tc04_crossesMidnight_keepsSegment() {
        Stop a = stop(p0, "22:00", "23:00");
        Stop c = stop(p2, "22:30", "23:30");
        Stop b = stop(p1, "23:35", "23:55");
        List<Stop> stops = List.of(a, c, b);

        DayResult out = run(day(TOMORROW, stops, stored(stops, 10, 5))).days().get(0);

        assertThat(out.status()).isEqualTo(DayStatus.UNCHANGED);
    }

    @Test
    void tc04b_overlappingOriginalAndSamePlace_negativeWaitIsZero_samePlaceLegIsZero() {
        Stop a = stop(p0, "08:00", "09:00");
        Stop c = stop(p2, "08:30", "09:30");
        Stop b = stop(p0, "09:40", "10:10");
        List<Stop> stops = List.of(a, c, b);

        DayResult out = run(day(TOMORROW, stops, stored(stops, 10, 10))).days().get(0);

        assertThat(out.status()).isEqualTo(DayStatus.CHANGED);
        assertThat(out.travelMinutes()).isEqualTo(new Minutes(20, 10));
        assertThat(out.activities()).containsExactly(
                placed(a, "08:00", "09:00"),
                placed(b, "09:00", "09:30"),
                placed(c, "09:40", "10:40"));
    }

    @Test
    void tc05_newLegUnknown_keepsSegment() {
        Stop a = stop(p0, "08:00", "09:00");
        Stop c = stop(p2, "09:10", "10:10");
        Stop b = stop(p1, "10:20", "11:20");
        List<Stop> stops = List.of(a, c, b);
        LegMinutes unknownToP1 = (from, to) -> to.id().equals(p1.id()) ? null : legs.minutes(from, to);

        Result r = ItineraryReorder.optimize(List.of(day(TOMORROW, stops, stored(stops, 10, 5))), TODAY,
                unknownToP1);

        assertThat(r.days().get(0).status()).isEqualTo(DayStatus.UNCHANGED);
        assertThat(r.days().get(0).travelMinutes()).isEqualTo(new Minutes(15, 15));
    }

    @Test
    void tc06_storedLegMissingOrUnknown_orPlaceWithoutCoordinates_routeDataMissing() {
        Stop a = stop(p0, "08:00", "09:00");
        Stop c = stop(p2, "09:10", "10:10");
        Stop b = stop(p1, "10:20", "11:20");
        List<Stop> stops = List.of(a, c, b);
        List<Stop> noCoords = List.of(a, stop(withoutCoordinates(p2), "09:10", "10:10"), b);

        Result unknown = run(day(TOMORROW, stops, stored(stops, 10, null)));
        Result missing = run(day(TOMORROW, stops, stored(stops, 10, 5).subList(0, 1)));
        Result coords = run(day(TOMORROW, noCoords, stored(noCoords, 10, 5)));

        for (Result r : List.of(unknown, missing, coords)) {
            DayResult d = r.days().get(0);
            assertThat(d.status()).isEqualTo(DayStatus.SKIPPED);
            assertThat(d.skipReason()).isEqualTo(SkipReason.ROUTE_DATA_MISSING);
            assertThat(d.travelMinutes()).isNull();
            assertThat(r.outcome()).isEqualTo(Outcome.INSUFFICIENT_DATA);
            assertThat(r.travelMinutes()).isNull();
        }
    }

    @Test
    void tc07_alreadyBestOrTooFewActivities_unchanged() {
        Stop a = stop(p0, "08:00", "09:00");
        Stop b = stop(p1, "09:10", "10:10");
        Stop c = stop(p2, "10:20", "11:20");
        List<Stop> best = List.of(a, b, c);
        List<Stop> two = List.of(stop(p2, "08:00", "09:00"), stop(p0, "09:20", "10:00"));

        Result r = run(day(TOMORROW, best, stored(best, 5, 5)), day(TOMORROW.plusDays(1), two, stored(two, 10)));

        assertThat(r.days()).extracting(DayResult::status).containsExactly(DayStatus.UNCHANGED, DayStatus.UNCHANGED);
        assertThat(r.days()).extracting(DayResult::travelMinutes)
                .containsExactly(new Minutes(10, 10), new Minutes(10, 10));
        assertThat(r.outcome()).isEqualTo(Outcome.NO_IMPROVEMENT);
        assertThat(r.travelMinutes()).isEqualTo(new Minutes(20, 20));
    }

    @Test
    void tc08_todayPastAndIntercity_skipped_noDaysLeft() {
        Stop a = stop(p0, "08:00", "09:00");
        Stop c = stop(p2, "09:10", "10:10");
        Stop b = stop(p1, "10:20", "11:20");
        List<Stop> stops = List.of(a, c, b);
        DayInput yesterday = day(TODAY.minusDays(1), stops, stored(stops, 10, 5));
        DayInput today = day(TODAY, stops, stored(stops, 10, 5));
        DayInput intercity = new DayInput(TOMORROW, 3, true, stops, stored(stops, 10, 5));

        Result r = run(yesterday, today, intercity);

        assertThat(r.days()).extracting(DayResult::skipReason).containsExactly(SkipReason.NOT_UPCOMING,
                SkipReason.NOT_UPCOMING, SkipReason.INTERCITY_TRAVEL_DAY);
        assertThat(r.days()).allSatisfy(d -> {
            assertThat(d.status()).isEqualTo(DayStatus.SKIPPED);
            assertThat(d.activities()).isEmpty();
        });
        assertThat(r.outcome()).isEqualTo(Outcome.NO_DAYS_LEFT);
        assertThat(r.travelMinutes()).isNull();
    }

    @Test
    void tc08_mixedDays_improved_totalsOverChangedAndUnchanged() {
        Stop a = stop(p0, "08:00", "09:00");
        Stop c = stop(p2, "09:10", "10:10");
        Stop b = stop(p1, "10:20", "11:20");
        List<Stop> detour = List.of(a, c, b);
        List<Stop> two = List.of(stop(p2, "08:00", "09:00"), stop(p0, "09:20", "10:00"));
        List<Stop> broken = List.of(stop(p0, "08:00", "09:00"), stop(p1, "09:20", "10:00"));

        Result r = run(day(TODAY, detour, stored(detour, 10, 5)),
                day(TOMORROW, detour, stored(detour, 10, 5)),
                day(TOMORROW.plusDays(1), two, stored(two, 10)),
                day(TOMORROW.plusDays(2), broken, stored(broken, (Integer) null)));

        assertThat(r.days()).extracting(DayResult::status).containsExactly(DayStatus.SKIPPED, DayStatus.CHANGED,
                DayStatus.UNCHANGED, DayStatus.SKIPPED);
        assertThat(r.outcome()).isEqualTo(Outcome.IMPROVED);
        assertThat(r.travelMinutes()).isEqualTo(new Minutes(25, 20));
    }
}
