package com.aitravelplanner.costing.domain;

import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import static com.aitravelplanner.costing.domain.CostCalculator.*;
import static com.aitravelplanner.costing.domain.CostEstimate.*;
import static org.junit.jupiter.api.Assertions.*;

class CostCalculatorTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-26T07:05:30Z"), ZoneOffset.UTC);
    private static final Source PLACE = new Source("Nguồn dữ liệu địa điểm", Instant.parse("2026-10-20T00:00:00Z"));
    private static final Source ROUTE = new Source("Dịch vụ tuyến đường", null);
    private static Price price(long v, Unit u, Source source) { return new Price(v, u, source); }
    private static Price missing(Unit u) { return new Price(null, u, null); }
    private static List<Price> dailyDining(Price price, int days) { return java.util.Collections.nCopies(days, price); }
    private static LodgingStay lodging(Price price, int nights) { return new LodgingStay(price, nights); }
    private static CategoryEstimate category(CostEstimate estimate, Category cat) {
        return estimate.categories().stream().filter(c -> c.category() == cat).findFirst().orElseThrow();
    }

    @Test void contractExample6237000_includesPartialTickets_andCorrectSources() {
        // Exact itinerary-api.md v0.1 §3.8 fixture, NOT an invented breakdown.
        Input input = new Input(3, 3, 10_000_000L,
                List.of(lodging(price(600_000, Unit.ROOM_NIGHT, PLACE), 2)),
                dailyDining(price(80_000, Unit.PERSON_MEAL, PLACE), 3),
                List.of(price(120_000, Unit.PERSON_TICKET, PLACE), missing(Unit.PERSON_TICKET)),
                List.of(new TransportLeg(price(250_000, Unit.VEHICLE_LEG, ROUTE), 3)),
                false, List.of());
        CostEstimate result = CostCalculator.calculate(input, CLOCK);
        assertEquals(6_237_000L, result.totalVnd());
        assertEquals(Long.valueOf(2_400_000L), category(result, Category.LODGING).amountVnd());
        assertEquals(Long.valueOf(2_160_000L), category(result, Category.DINING).amountVnd());
        assertEquals(Long.valueOf(360_000L), category(result, Category.ATTRACTION_TICKETS).amountVnd());
        assertEquals(Status.PARTIAL, category(result, Category.ATTRACTION_TICKETS).status());
        assertEquals(Long.valueOf(750_000L), category(result, Category.TRANSPORT).amountVnd());
        assertEquals(Long.valueOf(567_000L), category(result, Category.CONTINGENCY).amountVnd());
        assertNull(category(result, Category.PARKING).amountVnd());
        assertEquals(Status.NOT_APPLICABLE, category(result, Category.PARKING).status());
        assertTrue(result.isEstimate());
        assertTrue(result.isIncomplete());
        assertEquals(List.of("attraction_tickets"), result.notIncluded());
        assertEquals(0L, result.overBudgetVnd());
        assertFalse(result.isOverBudget());
        assertEquals(3, result.travelerCountUsed());
        assertFalse(result.isTravelerCountAssumed());
        assertEquals(CLOCK.instant(), result.calculatedAt());
        assertEquals(List.of(PLACE), category(result, Category.LODGING).sources());
        assertEquals(List.of(ROUTE), category(result, Category.TRANSPORT).sources());
        assertTrue(category(result, Category.LODGING).basedOnTopChoice());
        assertTrue(category(result, Category.DINING).basedOnTopChoice());
    }

    @Test void unknownTravelerAssumesOne_overBudgetAndRoundsReserveUp() {
        CostEstimate result = CostCalculator.calculate(new Input(2, null, 1000L,
                List.of(lodging(price(1_001, Unit.ROOM_NIGHT, PLACE), 1)), dailyDining(price(0, Unit.PERSON_MEAL, PLACE), 2),
                List.of(), List.of(), false, List.of()), CLOCK);
        assertTrue(result.isTravelerCountAssumed());
        assertEquals(1, result.travelerCountUsed());
        assertEquals(Long.valueOf(1_000L), category(result, Category.CONTINGENCY).amountVnd());
        assertEquals(2_001L, result.totalVnd());
        assertEquals(1_001L, result.overBudgetVnd());
        assertTrue(result.isOverBudget());
    }

    @Test void noPriceIsUnknown_notZero_andFreePriceIsKnownZero() {
        CostEstimate result = CostCalculator.calculate(new Input(2, 2, null,
                List.of(lodging(missing(Unit.ROOM_NIGHT), 1)), dailyDining(missing(Unit.PERSON_MEAL), 2),
                List.of(missing(Unit.PERSON_TICKET)), List.of(), false, List.of()), CLOCK);
        assertNull(category(result, Category.LODGING).amountVnd());
        assertEquals(Status.UNKNOWN, category(result, Category.DINING).status());
        assertEquals(List.of("lodging", "dining", "attraction_tickets"), result.notIncluded());
        assertTrue(result.isIncomplete());
        assertEquals(0, result.totalVnd()); // known subtotal; NOT a representation of missing prices
        assertEquals(Status.KNOWN, category(result, Category.TRANSPORT).status());
        assertEquals(Long.valueOf(0L), category(result, Category.TRANSPORT).amountVnd());
        CostEstimate free = CostCalculator.calculate(new Input(1, 1, 0L,
                List.of(), dailyDining(price(0, Unit.PERSON_MEAL, PLACE), 1),
                List.of(), List.of(), false, List.of()), CLOCK);
        assertEquals(Status.NOT_APPLICABLE, category(free, Category.LODGING).status());
        assertEquals(0L, free.totalVnd());
        assertFalse(free.isIncomplete());
    }

    @Test void parkingApplicableCanBePartial_withoutAffectingAbsentParking() {
        CostEstimate result = CostCalculator.calculate(new Input(1, 2, 5_000L,
                List.of(), dailyDining(price(0, Unit.PERSON_MEAL, PLACE), 1),
                List.of(), List.of(), true,
                List.of(price(1_000, Unit.PARKING_FEE, PLACE), missing(Unit.PARKING_FEE))), CLOCK);
        assertEquals(Status.PARTIAL, category(result, Category.PARKING).status());
        assertEquals(List.of("parking"), result.notIncluded());
        assertEquals(2_000L, result.totalVnd());
    }

    @Test void invalidInputsRejectNegativePricesWrongUnitsOrZeroTravelers() {
        assertThrows(IllegalArgumentException.class, () -> new Price(-1L, Unit.PERSON_MEAL, null));
        assertThrows(IllegalArgumentException.class, () -> new TransportLeg(price(5, Unit.PERSON_MEAL, PLACE), 1));
        assertThrows(IllegalArgumentException.class, () -> new Input(1, 0, 1L,
                List.of(), dailyDining(missing(Unit.PERSON_MEAL), 1), List.of(), List.of(), false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Input(1, 1, -1L,
                List.of(), dailyDining(missing(Unit.PERSON_MEAL), 1), List.of(), List.of(), false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Input(1, 1, 0L,
                List.of(), dailyDining(missing(Unit.PERSON_MEAL), 1), List.of(), List.of(), false,
                List.of(price(100, Unit.PARKING_FEE, PLACE))));
    }

    @Test void overflowRejectsRatherThanWrapping() {
        Input input = new Input(3, 3, null, List.of(lodging(price(Long.MAX_VALUE, Unit.ROOM_NIGHT, PLACE), 2)),
                dailyDining(price(0, Unit.PERSON_MEAL, PLACE), 3), List.of(), List.of(), false, List.of());
        assertThrows(ArithmeticException.class, () -> CostCalculator.calculate(input, CLOCK));
    }

    @Test void diningUsesRankOnePriceForEachDay() {
        Input input = new Input(3, 2, null,
                List.of(lodging(price(100_000, Unit.ROOM_NIGHT, PLACE), 1),
                        lodging(price(200_000, Unit.ROOM_NIGHT, PLACE), 1)),
                List.of(price(10_000, Unit.PERSON_MEAL, PLACE), price(20_000, Unit.PERSON_MEAL, PLACE),
                        price(30_000, Unit.PERSON_MEAL, PLACE)),
                List.of(), List.of(), false, List.of());

        CostEstimate result = CostCalculator.calculate(input, CLOCK);

        assertEquals(360_000L, category(result, Category.DINING).amountVnd());
        assertEquals(Status.KNOWN, category(result, Category.DINING).status());
    }

    @Test void lodgingUsesEachDestinationPriceAndUpstreamNightCount() {
        Input input = new Input(3, 3, null,
                List.of(lodging(price(500_000, Unit.ROOM_NIGHT, PLACE), 1),
                        lodging(price(700_000, Unit.ROOM_NIGHT, ROUTE), 1)),
                dailyDining(price(0, Unit.PERSON_MEAL, PLACE), 3),
                List.of(), List.of(), false, List.of());

        CostEstimate result = CostCalculator.calculate(input, CLOCK);

        assertEquals(2_400_000L, category(result, Category.LODGING).amountVnd());
        assertEquals(Status.KNOWN, category(result, Category.LODGING).status());
        assertEquals(List.of(PLACE, ROUTE), category(result, Category.LODGING).sources());
    }

    @Test void diningAggregatesKnownDaysAndMarksMissingDayPartial() {
        Input input = new Input(3, 2, null,
                List.of(lodging(price(1, Unit.ROOM_NIGHT, PLACE), 2)),
                List.of(price(10_000, Unit.PERSON_MEAL, PLACE), missing(Unit.PERSON_MEAL),
                        price(30_000, Unit.PERSON_MEAL, ROUTE)),
                List.of(), List.of(), false, List.of());

        CostEstimate result = CostCalculator.calculate(input, CLOCK);

        assertEquals(240_000L, category(result, Category.DINING).amountVnd());
        assertEquals(Status.PARTIAL, category(result, Category.DINING).status());
        assertTrue(result.isIncomplete());
        assertTrue(result.notIncluded().contains("dining"));
    }

    @Test void diningIsUnknownWhenEveryDailyPriceIsMissing() {
        Input input = new Input(2, 2, null,
                List.of(lodging(price(1, Unit.ROOM_NIGHT, PLACE), 1)),
                dailyDining(missing(Unit.PERSON_MEAL), 2),
                List.of(), List.of(), false, List.of());

        CostEstimate result = CostCalculator.calculate(input, CLOCK);

        assertNull(category(result, Category.DINING).amountVnd());
        assertEquals(Status.UNKNOWN, category(result, Category.DINING).status());
        assertTrue(result.notIncluded().contains("dining"));
    }

    @Test void lodgingAggregatesKnownDestinationsAndMarksMissingStayPartial() {
        Input input = new Input(3, 2, null,
                List.of(lodging(price(100_000, Unit.ROOM_NIGHT, PLACE), 1),
                        lodging(missing(Unit.ROOM_NIGHT), 1)),
                dailyDining(price(0, Unit.PERSON_MEAL, PLACE), 3),
                List.of(), List.of(), false, List.of());

        CostEstimate result = CostCalculator.calculate(input, CLOCK);

        assertEquals(100_000L, category(result, Category.LODGING).amountVnd());
        assertEquals(Status.PARTIAL, category(result, Category.LODGING).status());
        assertTrue(result.notIncluded().contains("lodging"));
    }

    @Test void lodgingIsUnknownWhenEveryRequiredStayPriceIsMissing() {
        Input input = new Input(2, 2, null,
                List.of(lodging(missing(Unit.ROOM_NIGHT), 1)),
                dailyDining(price(0, Unit.PERSON_MEAL, PLACE), 2),
                List.of(), List.of(), false, List.of());

        CostEstimate result = CostCalculator.calculate(input, CLOCK);

        assertNull(category(result, Category.LODGING).amountVnd());
        assertEquals(Status.UNKNOWN, category(result, Category.LODGING).status());
        assertTrue(result.notIncluded().contains("lodging"));
    }

    @Test void lodgingNightInputsMustMatchCalendarTripLength() {
        assertThrows(IllegalArgumentException.class, () -> new Input(3, 2, null,
                List.of(lodging(price(100_000, Unit.ROOM_NIGHT, PLACE), 1)),
                dailyDining(price(0, Unit.PERSON_MEAL, PLACE), 3),
                List.of(), List.of(), false, List.of()));
    }
}
