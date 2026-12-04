package com.aitravelplanner.planner.application;

import com.aitravelplanner.account.domain.TravelProfile;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.common.domain.TravelStyle;
import com.aitravelplanner.planner.domain.PlanningInput;
import com.aitravelplanner.planner.domain.RetainedActivity;
import com.aitravelplanner.trip.domain.Trip;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-011 · FR-T011-1 · AC-BE-20.1 → 20.7 · {@code trip-api.md} §3.3. */
class PlanningInputFactoryTest {

    static final UUID TRIP = UUID.fromString("01900000-0000-7000-8000-0000000b0001");
    static final UUID ACCOUNT = UUID.fromString("01900000-0000-7000-8000-0000000a0001");
    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final UUID HOI_AN = UUID.fromString("01900000-0000-7000-8000-000000000003");
    /** 09:05 giờ Việt Nam. */
    static final Instant NOW = Instant.parse("2026-12-01T02:05:00Z");

    static Trip trip(Integer travelers, List<Interest> interests, TransportMode transport) {
        return new Trip(TRIP, ACCOUNT, 1,
                List.of(new Trip.Stop(DA_NANG, "Đà Nẵng", 1), new Trip.Stop(HOI_AN, "Hội An", 2)),
                LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 10), "Asia/Ho_Chi_Minh", 9_000_000L,
                LocalTime.of(9, 0), LocalTime.of(18, 0), travelers, interests, transport, false, List.of(),
                NOW, NOW);
    }

    static TravelProfile profile(List<Interest> interests, TransportMode transport) {
        return new TravelProfile(30, interests, TravelStyle.values()[0], 5_000_000L, transport, NOW);
    }

    @Test
    void copiesTripFields_inDestinationOrder_localCreationTime() {
        PlanningInput in = PlanningInputFactory.from(trip(3, List.of(Interest.NATURE), TransportMode.TAXI_RIDE_HAILING),
                profile(List.of(Interest.FOOD), TransportMode.MOTORBIKE), NOW);

        assertThat(in.tripId()).isEqualTo(TRIP);
        assertThat(in.destinations()).extracting(PlanningInput.Destination::id).containsExactly(DA_NANG, HOI_AN);
        assertThat(in.startDate()).isEqualTo(LocalDate.of(2026, 12, 8));
        assertThat(in.endDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(in.calendarDays()).isEqualTo(3);
        assertThat(in.timezone()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(in.budgetVnd()).isEqualTo(9_000_000L);
        assertThat(in.departureTime()).isEqualTo(LocalTime.of(9, 0));
        assertThat(in.returnTime()).isEqualTo(LocalTime.of(18, 0));
        assertThat(in.createdAt()).isEqualTo(NOW);
        assertThat(in.createdAtLocal()).isEqualTo(LocalDateTime.of(2026, 12, 1, 9, 5));
    }

    @Test
    void tripOptionalFieldsDifferFromProfile_tripWins() {
        PlanningInput in = PlanningInputFactory.from(trip(3, List.of(Interest.NATURE), TransportMode.TAXI_RIDE_HAILING),
                profile(List.of(Interest.FOOD), TransportMode.MOTORBIKE), NOW);

        assertThat(in.interests()).containsExactly(Interest.NATURE);
        assertThat(in.usePopularPlaces()).isFalse();
        assertThat(in.transportMode()).isEqualTo(TransportMode.TAXI_RIDE_HAILING);
        assertThat(in.travelerCountUsed()).isEqualTo(3);
        assertThat(in.isTravelerCountAssumed()).isFalse();
    }

    @Test
    void tripWithoutInterests_profileHasFood_effectiveIsFood() {
        PlanningInput in = PlanningInputFactory.from(trip(2, List.of(), null),
                profile(List.of(Interest.FOOD), null), NOW);

        assertThat(in.interests()).containsExactly(Interest.FOOD);
        assertThat(in.usePopularPlaces()).isFalse();
    }

    @Test
    void noInterestsAnywhere_emptyAndPopularPlaces_nothingAssigned() {
        PlanningInput fromNull = PlanningInputFactory.from(trip(2, null, null), TravelProfile.empty(), NOW);
        PlanningInput fromEmpty = PlanningInputFactory.from(trip(2, List.of(), null), profile(List.of(), null), NOW);

        assertThat(fromNull.interests()).isEmpty();
        assertThat(fromNull.usePopularPlaces()).isTrue();
        assertThat(fromEmpty.interests()).isEmpty();
        assertThat(fromEmpty.usePopularPlaces()).isTrue();
    }

    @Test
    void tripWithoutTransport_usesProfile_bothEmpty_null() {
        PlanningInput fromProfile = PlanningInputFactory.from(trip(2, null, null),
                profile(null, TransportMode.MOTORBIKE), NOW);
        PlanningInput none = PlanningInputFactory.from(trip(2, null, null), TravelProfile.empty(), NOW);

        assertThat(fromProfile.transportMode()).isEqualTo(TransportMode.MOTORBIKE);
        assertThat(none.transportMode()).isNull();
    }

    @Test
    void travelerCountNull_oneAssumed() {
        PlanningInput in = PlanningInputFactory.from(trip(null, null, null), TravelProfile.empty(), NOW);

        assertThat(in.travelerCountUsed()).isEqualTo(1);
        assertThat(in.isTravelerCountAssumed()).isTrue();
    }

    @Test
    void inputsAreNotModified() {
        Trip t = trip(null, List.of(Interest.NATURE), null);
        TravelProfile p = profile(List.of(Interest.FOOD), TransportMode.MOTORBIKE);
        Trip before = trip(null, List.of(Interest.NATURE), null);

        PlanningInputFactory.from(t, p, NOW);

        assertThat(t).isEqualTo(before);
        assertThat(p).isEqualTo(profile(List.of(Interest.FOOD), TransportMode.MOTORBIKE));
    }

    @Test
    void toFrame_carriesWindowInputs() {
        PlanningInput in = PlanningInputFactory.from(trip(2, null, null), TravelProfile.empty(), NOW);

        assertThat(in.toFrame().calendarDays()).isEqualTo(3);
        assertThat(in.toFrame().destinationIds()).containsExactly(DA_NANG, HOI_AN);
        assertThat(in.toFrame().departureTime()).isEqualTo(LocalTime.of(9, 0));
        assertThat(in.toFrame().createdAtLocal()).isEqualTo(LocalDateTime.of(2026, 12, 1, 9, 5));
    }

    /** TASK-023 FR-T023-1: không có hoạt động giữ lại ⇒ đầu vào như lần tạo đầu; có ⇒ mang nguyên danh sách. */
    @Test
    void retained_emptyEqualsInitialInput_listCarriedAsIs() {
        Trip t = trip(2, List.of(Interest.NATURE), TransportMode.TAXI_RIDE_HAILING);
        PlanningInput initial = PlanningInputFactory.from(t, TravelProfile.empty(), NOW);
        PlanningInput empty = PlanningInputFactory.from(t, TravelProfile.empty(), NOW, List.of());
        RetainedActivity kept = new RetainedActivity(LocalDate.of(2026, 12, 9), UUID.randomUUID(), LocalTime.of(9, 0),
                LocalTime.of(10, 0), true, false);
        PlanningInput withKept = PlanningInputFactory.from(t, TravelProfile.empty(), NOW, List.of(kept));

        assertThat(initial.retained()).isEmpty();
        assertThat(empty).isEqualTo(initial);
        assertThat(withKept.retained()).containsExactly(kept);
        assertThat(withKept.withRetained(List.of())).isEqualTo(initial);
    }
}
