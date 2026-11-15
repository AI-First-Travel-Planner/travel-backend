package com.aitravelplanner.trip.domain;

import com.aitravelplanner.trip.domain.ItineraryMismatch.Reason;
import com.aitravelplanner.trip.domain.ItineraryMismatch.State;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-007 · FR-T007-6 · AC-BE-18.3 phần tính lý do, AC-F27.4, F33.5 — hàm thuần (rule 03 luật 2). */
class ItineraryMismatchTest {

    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final UUID HOI_AN = UUID.fromString("01900000-0000-7000-8000-000000000003");
    static final UUID DA_LAT = UUID.fromString("01900000-0000-7000-8000-000000000004");
    static final LocalDate START = LocalDate.parse("2026-12-01");
    static final LocalDate END = LocalDate.parse("2026-12-03");

    static Trip before() {
        return new Trip(UUID.fromString("01900000-0000-7000-8000-0000000b0001"),
                UUID.fromString("01900000-0000-7000-8000-0000000a0001"), 1,
                List.of(new Trip.Stop(DA_NANG, "Đà Nẵng", 1), new Trip.Stop(HOI_AN, "Hội An", 2)),
                START, END, "Asia/Ho_Chi_Minh", 10_000_000L, null, null, null, null, null, false, List.of(),
                Instant.parse("2026-10-26T07:00:00Z"), Instant.parse("2026-10-26T07:00:00Z"));
    }

    static Trip.Draft after(List<UUID> destinations, LocalDate start, LocalDate end, long budget, Integer travelers) {
        return new Trip.Draft(destinations, start, end, budget, null, null, travelers, null, null);
    }

    @Test
    void startDateChanged_isDatesChanged() {
        assertThat(ItineraryMismatch.reasons(before(),
                after(List.of(DA_NANG, HOI_AN), START.plusDays(1), END, 10_000_000L, null)))
                .containsExactly(Reason.DATES_CHANGED);
    }

    @Test
    void endDateChanged_isDatesChanged() {
        assertThat(ItineraryMismatch.reasons(before(),
                after(List.of(DA_NANG, HOI_AN), START, END.plusDays(1), 10_000_000L, null)))
                .containsExactly(Reason.DATES_CHANGED);
    }

    @Test
    void destinationAddedRemovedOrReplaced_isDestinationsChanged() {
        assertThat(ItineraryMismatch.reasons(before(),
                after(List.of(DA_NANG, HOI_AN, DA_LAT), START, END, 10_000_000L, null)))
                .containsExactly(Reason.DESTINATIONS_CHANGED);
        assertThat(ItineraryMismatch.reasons(before(), after(List.of(DA_NANG), START, END, 10_000_000L, null)))
                .containsExactly(Reason.DESTINATIONS_CHANGED);
        assertThat(ItineraryMismatch.reasons(before(),
                after(List.of(DA_NANG, DA_LAT), START, END, 10_000_000L, null)))
                .containsExactly(Reason.DESTINATIONS_CHANGED);
    }

    @Test
    void sameDestinationsNewOrder_isDestinationOrderChanged() {
        assertThat(ItineraryMismatch.reasons(before(),
                after(List.of(HOI_AN, DA_NANG), START, END, 10_000_000L, null)))
                .containsExactly(Reason.DESTINATION_ORDER_CHANGED);
    }

    @Test
    void datesAndDestinationsChanged_bothReasonsInEnumOrder() {
        assertThat(ItineraryMismatch.reasons(before(),
                after(List.of(DA_LAT, HOI_AN), START, END.plusDays(1), 10_000_000L, null)))
                .containsExactly(Reason.DATES_CHANGED, Reason.DESTINATIONS_CHANGED);
    }

    @Test
    void onlyBudgetOrTravelersChanged_noReason() {
        assertThat(ItineraryMismatch.reasons(before(), after(List.of(DA_NANG, HOI_AN), START, END, 5_000_000L, 3)))
                .isEmpty();
    }

    @Test
    void reasonValues_matchContractEnum() {
        assertThat(List.of(Reason.values())).extracting(Reason::value)
                .containsExactly("dates_changed", "destinations_changed", "destination_order_changed");
    }

    @Test
    void withItinerary_setsFlag_andUnionsWithStoredReasons_noDuplicates_enumOrder() {
        State s = ItineraryMismatch.merge(true, true, List.of("destination_order_changed"),
                List.of(Reason.DESTINATION_ORDER_CHANGED, Reason.DATES_CHANGED));
        assertThat(s.mismatch()).isTrue();
        assertThat(s.reasons()).containsExactly("dates_changed", "destination_order_changed");
    }

    @Test
    void withItinerary_noChange_keepsStoredState() {
        State s = ItineraryMismatch.merge(true, false, List.of(), List.of());
        assertThat(s.mismatch()).isFalse();
        assertThat(s.reasons()).isEmpty();
    }

    @Test
    void withoutItinerary_keepsStoredState() {
        State s = ItineraryMismatch.merge(false, false, List.of(),
                List.of(Reason.DATES_CHANGED, Reason.DESTINATIONS_CHANGED));
        assertThat(s.mismatch()).isFalse();
        assertThat(s.reasons()).isEmpty();
    }
}
