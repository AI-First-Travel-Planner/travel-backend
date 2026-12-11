package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.routing.application.RoutingFakes;
import com.aitravelplanner.trip.application.DestinationService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.place;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** TASK-040 §10 TC-5, TC-6 — pipeline chỉ nhận thứ tự mới khi không làm tệ hơn, không gọi thêm tuyến (FR-T040-3, 4). */
class PlanPipelineOrderTest {

    static final UUID A = id(1);
    static final UUID B = id(2);
    static final UUID C = id(3);
    static final UUID D = id(4);

    static UUID id(int n) {
        return new UUID(0x0190_0000_0000_7000L, 0x8000_0000_00d0_0000L + n);
    }

    /** Điểm tham quan Đà Nẵng 60 phút, mở mọi ngày {@code opens}–{@code closes}, cách tâm {@code units} × 0,01 độ kinh. */
    static Place attraction(UUID id, double units, LocalTime opens, LocalTime closes) {
        Place.Coordinates c = new Place.Coordinates(new BigDecimal("16.0544"),
                new BigDecimal("108.2022").add(BigDecimal.valueOf(units).multiply(new BigDecimal("0.01"))));
        Place.OpeningHours hours = new Place.OpeningHours(DataStatus.KNOWN, IntStream.rangeClosed(1, 7)
                .mapToObj(d -> new Place.DayHours(d, false, List.of(new Place.Period(opens, closes)))).toList(),
                List.of(), "test", Instant.EPOCH);
        return new Place(id, DA_NANG, PlaceType.ATTRACTION, "Thử " + id, c, List.of(), null, hours,
                new Place.VisitDuration(60, DataStatus.KNOWN, "test", Instant.EPOCH), null, null, null, null,
                "test", Instant.EPOCH);
    }

    /** Địa điểm mock + bốn điểm A (0), B (3), C (1), D (2) trên một đường; B đóng cửa lúc {@code bCloses}. */
    static PlaceService places(LocalTime bCloses) {
        MockPlaceSource mockSource = new MockPlaceSource();
        List<Place> extra = List.of(
                attraction(A, 0, LocalTime.of(8, 0), LocalTime.of(17, 0)),
                attraction(B, 3, LocalTime.of(8, 0), bCloses),
                attraction(C, 1, LocalTime.of(8, 0), LocalTime.of(17, 0)),
                attraction(D, 2, LocalTime.of(8, 0), LocalTime.of(17, 0)));
        return new PlaceService(destination -> {
            List<Place> out = new ArrayList<>(mockSource.placesOf(destination));
            if (destination.equals(DA_NANG)) {
                out.addAll(extra);
            }
            return out;
        }, mock(DestinationService.class));
    }

    static PlannerResponse morning(UUID... ids) {
        return new PlannerResponse(List.of(new OptionChoice(List.of(
                new DayChoice(1, List.of(ids), List.of(), List.of())))));
    }

    static List<UUID> order(PipelineResult r) {
        return r.options().get(0).plan().days().get(0).activities().stream()
                .sorted(Comparator.comparing(Activity::startTime)).map(a -> a.place().id()).toList();
    }

    @Test
    void ac1_shorterOrderAccepted() {
        PipelineResult r = new PlanPipeline(places(LocalTime.of(17, 0)), req -> morning(A, B, C, D), 15)
                .run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());

        assertThat(order(r)).containsExactly(A, C, D, B);
    }

    @Test
    void tc5_newOrderDropsPlaceClosingAt1100_keepsAiOrder() {
        // Thứ tự AI: A 08:00, B 09:15–10:15 (đóng 11:00), C, D ⇒ đủ 4. Thứ tự ngắn hơn A, C, D, B đưa B tới 11:45 ⇒ rơi.
        PipelineResult r = new PlanPipeline(places(LocalTime.of(11, 0)), req -> morning(A, B, C, D), 15)
                .run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());

        assertThat(order(r)).containsExactly(A, B, C, D);
        assertThat(r.options().get(0).plan().dropped()).isEmpty();
    }

    @Test
    void tc6_routeCalls_notMoreThanWhenAiOrderIsAlreadyShortest() {
        RoutingFakes.CountingProvider zigzagProvider = new RoutingFakes.CountingProvider(
                p -> RouteResult.available(600, 2_000, "poly"));
        RoutingFakes.CountingProvider straightProvider = new RoutingFakes.CountingProvider(
                p -> RouteResult.available(600, 2_000, "poly"));

        PipelineResult zigzag = new PlanPipeline(places(LocalTime.of(17, 0)), req -> morning(A, B, C, D),
                RoutingFakes.service(zigzagProvider), 15).run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());
        PipelineResult straight = new PlanPipeline(places(LocalTime.of(17, 0)), req -> morning(A, C, D, B),
                RoutingFakes.service(straightProvider), 15).run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());

        assertThat(order(zigzag)).isEqualTo(order(straight));
        assertThat(zigzagProvider.calls).hasSameSizeAs(straightProvider.calls);
    }

    @Test
    void ac4_placesStayInTheirSlotAndDay() {
        // Sáng: B (xa), A; chiều: D, C. Sắp lại chỉ trong buổi: B không sang chiều, D không sang sáng.
        PlannerResponse response = new PlannerResponse(List.of(new OptionChoice(List.of(
                new DayChoice(1, List.of(B, A), List.of(D, C), List.of())))));

        PipelineResult r = new PlanPipeline(places(LocalTime.of(17, 0)), req -> response, 15)
                .run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());

        List<Activity> acts = r.options().get(0).plan().days().get(0).activities();
        assertThat(acts).filteredOn(a -> List.of(A, B).contains(a.place().id()))
                .allSatisfy(a -> assertThat(a.startTime()).isBefore(LocalTime.of(12, 0)));
        assertThat(acts).filteredOn(a -> List.of(C, D).contains(a.place().id()))
                .allSatisfy(a -> assertThat(a.startTime()).isAfterOrEqualTo(LocalTime.of(12, 0)));
    }

    @Test
    void ac3_missingCoordinates_keepsAiOrder() {
        // …0205 của dữ liệu mock không có toạ độ ⇒ cả buổi giữ thứ tự AI.
        PipelineResult r = new PlanPipeline(places(LocalTime.of(17, 0)), req -> morning(A, B, place("0205"), C), 15)
                .run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());

        assertThat(order(r)).containsExactly(A, B, place("0205"), C);
    }

    @Test
    void ac5_sameInputTwice_sameResult() {
        PipelineResult first = new PlanPipeline(places(LocalTime.of(17, 0)), req -> morning(A, B, C, D), 15)
                .run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());
        PipelineResult second = new PlanPipeline(places(LocalTime.of(17, 0)), req -> morning(A, B, C, D), 15)
                .run(input(9_000_000L, 1, DA_NANG), s -> { }, ids());

        assertThat(first).isEqualTo(second);
    }
}
