package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.itinerary.persistence.ItineraryLegEntity;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.routing.application.RouteService;
import com.aitravelplanner.routing.application.RoutingFakes;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-033 §10 TC-07, TC-09 — tính chặng nội thành của một ngày đã sửa (FR-T033-2, FR-T033-4). */
class ItineraryLegRecalculatorTest {

    static final UUID DEST = UUID.fromString("01900000-0000-7000-8000-000000000001");
    static final Place A = RoutingFakes.place(1, "21.0287", "105.8524");
    static final Place B = RoutingFakes.place(2, "21.0368", "105.8346");
    static final Place NO_COORD = RoutingFakes.place(3, null, null);
    static final Place C = RoutingFakes.place(4, "21.0400", "105.8400");

    static ItineraryLegRecalculator.Stop stop(Place p, String start, String end) {
        return new ItineraryLegRecalculator.Stop(UUID.randomUUID(), LocalTime.parse(start), LocalTime.parse(end), p);
    }

    static List<ItineraryLegEntity.Values> legs(RouteService routes, TransportMode mode,
                                                List<ItineraryLegRecalculator.Stop> stops) {
        return ItineraryLegRecalculator.legsOfDay(DEST, stops, routes.forJob(mode), routes);
    }

    @Test
    void sortsByTime_onePerAdjacentPair_withSourceAndPolyline() {
        RouteService routes = RoutingFakes.service(new RoutingFakes.CountingProvider(
                p -> RouteResult.available(600, 2_000, "poly")));
        ItineraryLegRecalculator.Stop s1 = stop(A, "09:00", "10:00");
        ItineraryLegRecalculator.Stop s2 = stop(B, "11:00", "12:00");
        ItineraryLegRecalculator.Stop s3 = stop(C, "13:00", "14:00");

        List<ItineraryLegEntity.Values> out = legs(routes, TransportMode.MOTORBIKE, List.of(s3, s1, s2));

        assertThat(out).extracting(ItineraryLegEntity.Values::fromActivityId)
                .containsExactly(s1.activityId(), s2.activityId());
        assertThat(out).extracting(ItineraryLegEntity.Values::toActivityId)
                .containsExactly(s2.activityId(), s3.activityId());
        assertThat(out).allSatisfy(v -> {
            assertThat(v.scope()).isEqualTo("intracity");
            assertThat(v.fromDestinationId()).isEqualTo(DEST);
            assertThat(v.toDestinationId()).isEqualTo(DEST);
            assertThat(v.transportMode()).isEqualTo("motorbike");
            assertThat(v.durationMinutes()).isNotNull();
            assertThat(v.distanceMeters()).isEqualTo(2_000);
            assertThat(v.costVnd()).isNull();
            assertThat(v.estimate()).isTrue();
            assertThat(v.source()).isEqualTo(routes.sourceName(
                    com.aitravelplanner.integrations.routes.RouteProfile.MOTOR_SCOOTER));
            assertThat(v.routeStatus()).isEqualTo("available");
            assertThat(v.encodedPolyline()).isEqualTo("poly");
            assertThat(v.id()).isNotNull();
        });
    }

    @Test
    void tc07_providerDown_unknownUnavailable_noThrow() {
        RouteService routes = RoutingFakes.service(new RoutingFakes.CountingProvider(p -> null));

        List<ItineraryLegEntity.Values> out = legs(routes, TransportMode.MOTORBIKE,
                List.of(stop(A, "09:00", "10:00"), stop(B, "11:00", "12:00")));

        assertThat(out).singleElement().satisfies(v -> {
            assertThat(v.durationMinutes()).isNull();
            assertThat(v.distanceMeters()).isNull();
            assertThat(v.routeStatus()).isEqualTo("unavailable");
            assertThat(v.encodedPolyline()).isNull();
        });
    }

    @Test
    void tc09_placeWithoutCoordinatesInMiddle_adjacentUnknown_othersComputed() {
        RouteService routes = RoutingFakes.service(new RoutingFakes.CountingProvider(
                p -> RouteResult.available(600, 2_000, "poly")));

        List<ItineraryLegEntity.Values> out = legs(routes, TransportMode.MOTORBIKE, List.of(
                stop(A, "08:00", "09:00"), stop(B, "09:30", "10:00"), stop(NO_COORD, "11:00", "12:00"),
                stop(C, "13:00", "14:00")));

        assertThat(out).extracting(ItineraryLegEntity.Values::routeStatus)
                .containsExactly("available", "unavailable", "unavailable");
        assertThat(out.get(1).durationMinutes()).isNull();
    }

    @Test
    void zeroOrOneStop_noLegs_missingPlaceSkipsPair() {
        RouteService routes = RoutingFakes.service(new RoutingFakes.CountingProvider(
                p -> RouteResult.available(600, 2_000, "poly")));

        assertThat(legs(routes, null, List.of())).isEmpty();
        assertThat(legs(routes, null, List.of(stop(A, "09:00", "10:00")))).isEmpty();
        assertThat(legs(routes, null, List.of(stop(A, "09:00", "10:00"), stop(null, "11:00", "12:00"))))
                .isEmpty();
    }

    /** TASK-170 TC-09 — nơi ghim có số phút; nơi tự gõ không có toạ độ thì chặng chưa xác định, không bỏ qua. */
    @Test
    void task170_tc09_pinnedHasMinutes_manualUnknown() {
        RouteService routes = RoutingFakes.service(new RoutingFakes.CountingProvider(
                p -> RouteResult.available(600, 2_000, "poly")));

        List<ItineraryLegEntity.Values> out = legs(routes, TransportMode.MOTORBIKE, List.of(
                stop(A, "08:00", "09:00"), stop(RoutingFakes.pinned(8, "21.0368", "105.8346"), "09:30", "10:00"),
                stop(RoutingFakes.pinned(9, null, null), "11:00", "12:00")));

        assertThat(out).hasSize(2);
        assertThat(out.get(0).durationMinutes()).isEqualTo(15);
        assertThat(out.get(1).durationMinutes()).isNull();
        assertThat(out.get(1).routeStatus()).isEqualTo("unavailable");
    }
}
