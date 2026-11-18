package com.aitravelplanner.costing.domain;

import java.math.BigInteger;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static com.aitravelplanner.costing.domain.CostEstimate.*;

/** Pure calculation: no I/O, DB or AI. Input unit prices must be validated by source adapters. */
public final class CostCalculator {
    private CostCalculator() { }

    public enum Unit { ROOM_NIGHT, PERSON_MEAL, PERSON_TICKET, VEHICLE_LEG, PARKING_FEE }

    /** Null amount means unavailable, not zero. Zero is permitted as a confirmed free price. */
    public record Price(Long amountVnd, Unit unit, Source source) {
        public Price {
            Objects.requireNonNull(unit);
            if (amountVnd != null && amountVnd < 0) throw new IllegalArgumentException("Negative price");
        }
    }

    /** One transport leg, quoted price per vehicle times number of vehicles. */
    public record TransportLeg(Price pricePerVehicle, int vehicleCount) {
        public TransportLeg {
            Objects.requireNonNull(pricePerVehicle);
            requireUnit(pricePerVehicle, Unit.VEHICLE_LEG);
            if (vehicleCount < 1) throw new IllegalArgumentException("vehicleCount must be positive");
        }
    }

    /** Rank-1 lodging price and the destination night count supplied by the upstream itinerary. */
    public record LodgingStay(Price rank1RoomPrice, int nights) {
        public LodgingStay {
            Objects.requireNonNull(rank1RoomPrice);
            requireUnit(rank1RoomPrice, Unit.ROOM_NIGHT);
            if (nights < 0) throw new IllegalArgumentException("nights must not be negative");
        }
    }

    public record Input(int calendarDays, Integer travelerCount, Long budgetVnd,
                        List<LodgingStay> lodgingByDestination, List<Price> diningRank1ByDay,
                        List<Price> attractionTickets, List<TransportLeg> transportLegs,
                        boolean parkingApplies, List<Price> parkingFees) {
        public Input {
            if (calendarDays < 1) throw new IllegalArgumentException("calendarDays must be positive");
            if (travelerCount != null && travelerCount < 1) throw new IllegalArgumentException("travelerCount must be positive");
            if (budgetVnd != null && budgetVnd < 0) throw new IllegalArgumentException("Negative budget");
            lodgingByDestination = List.copyOf(Objects.requireNonNull(lodgingByDestination));
            lodgingByDestination.forEach(Objects::requireNonNull);
            long lodgingNights = lodgingByDestination.stream().mapToLong(LodgingStay::nights).sum();
            if (lodgingNights != calendarDays - 1L)
                throw new IllegalArgumentException("destination lodging nights must equal calendarDays - 1");
            diningRank1ByDay = List.copyOf(Objects.requireNonNull(diningRank1ByDay));
            if (diningRank1ByDay.size() != calendarDays)
                throw new IllegalArgumentException("one rank-1 dining price is required for each calendar day");
            diningRank1ByDay.forEach(p -> requireUnit(p, Unit.PERSON_MEAL));
            attractionTickets = List.copyOf(Objects.requireNonNull(attractionTickets));
            transportLegs = List.copyOf(Objects.requireNonNull(transportLegs));
            parkingFees = List.copyOf(Objects.requireNonNull(parkingFees));
            attractionTickets.forEach(p -> requireUnit(p, Unit.PERSON_TICKET));
            parkingFees.forEach(p -> requireUnit(p, Unit.PARKING_FEE));
            if (!parkingApplies && !parkingFees.isEmpty())
                throw new IllegalArgumentException("parkingFees provided when parking is not applicable");
        }
    }

    private static void requireUnit(Price price, Unit expected) {
        if (price.unit() != expected) throw new IllegalArgumentException("Expected unit " + expected);
    }

    public static CostEstimate calculate(Input input, Clock clock) {
        Objects.requireNonNull(input);
        Objects.requireNonNull(clock);
        int travelers = input.travelerCount() == null ? 1 : input.travelerCount();
        List<CategoryEstimate> categories = new ArrayList<>();
        List<CategoryEstimate> missing = new ArrayList<>();

        long nights = input.lodgingByDestination().stream().mapToLong(LodgingStay::nights).sum();
        if (nights == 0) {
            categories.add(new CategoryEstimate(Category.LODGING, null, Status.NOT_APPLICABLE, true, List.of()));
        } else {
            long roomCount = (travelers + 1L) / 2;
            List<WeightedPrice> stays = input.lodgingByDestination().stream()
                    .filter(stay -> stay.nights() > 0)
                    .map(stay -> new WeightedPrice(stay.rank1RoomPrice(), Math.multiplyExact((long) stay.nights(), roomCount)))
                    .toList();
            categories.add(multi(Category.LODGING, stays, true));
        }
        categories.add(multi(Category.DINING, input.diningRank1ByDay().stream()
                .map(p -> new WeightedPrice(p, Math.multiplyExact((long) travelers, 3L))).toList(), true));
        categories.add(multi(Category.ATTRACTION_TICKETS,
                input.attractionTickets().stream().map(p -> new WeightedPrice(p, travelers)).toList(), false));
        categories.add(multi(Category.TRANSPORT,
                input.transportLegs().stream().map(t -> new WeightedPrice(t.pricePerVehicle(), t.vehicleCount())).toList(), false));
        categories.add(input.parkingApplies()
                ? multi(Category.PARKING, input.parkingFees().stream().map(p -> new WeightedPrice(p, 1)).toList(), false)
                : new CategoryEstimate(Category.PARKING, null, Status.NOT_APPLICABLE, false, List.of()));

        BigInteger knownSubtotal = BigInteger.ZERO;
        boolean hasKnown = false;
        for (CategoryEstimate c : categories) {
            if (c.status() == Status.UNKNOWN || c.status() == Status.PARTIAL) missing.add(c);
            if (c.amountVnd() != null) {
                knownSubtotal = knownSubtotal.add(BigInteger.valueOf(c.amountVnd()));
                hasKnown = true;
            }
        }
        // ceil(10% subtotal / 1000) * 1000 = ceil(subtotal / 10000) * 1000.
        BigInteger contingency = knownSubtotal.add(BigInteger.valueOf(9_999))
                .divide(BigInteger.valueOf(10_000)).multiply(BigInteger.valueOf(1_000));
        CategoryEstimate reserve = hasKnown
                ? new CategoryEstimate(Category.CONTINGENCY, contingency.longValueExact(), Status.KNOWN, false, List.of())
                : new CategoryEstimate(Category.CONTINGENCY, null, Status.UNKNOWN, false, List.of());
        categories.add(reserve);
        long total = knownSubtotal.add(contingency).longValueExact();
        // Budget absent: no definitive over-budget claim; zero overage placeholder.
        long over = input.budgetVnd() == null ? 0 : (total > input.budgetVnd() ? Math.subtractExact(total, input.budgetVnd()) : 0L);
        return new CostEstimate(true, total, input.budgetVnd(), over > 0, over,
                !missing.isEmpty(), missing.stream().map(c -> c.category().id()).toList(), travelers, input.travelerCount() == null,
                categories, clock.instant());
    }

    private record WeightedPrice(Price price, long quantity) { }

    private static CategoryEstimate multi(Category category, List<WeightedPrice> items, boolean choice) {
        BigInteger total = BigInteger.ZERO;
        boolean hasKnown = false;
        boolean hasMissing = false;
        List<Source> sources = new ArrayList<>();
        for (WeightedPrice item : items) {
            if (item.price().amountVnd() == null) {
                hasMissing = true;
            } else {
                hasKnown = true;
                total = total.add(BigInteger.valueOf(item.price().amountVnd()).multiply(BigInteger.valueOf(item.quantity())));
                if (item.price().source() != null && !sources.contains(item.price().source())) sources.add(item.price().source());
            }
        }
        // Empty list means no expense of this category, known to be zero.
        if (items.isEmpty()) hasKnown = true;
        Status status = hasMissing ? (hasKnown ? Status.PARTIAL : Status.UNKNOWN) : Status.KNOWN;
        return new CategoryEstimate(category, hasKnown ? total.longValueExact() : null, status, choice, sources);
    }
}
