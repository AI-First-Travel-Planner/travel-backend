package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.costing.application.PlanCostInputs;
import com.aitravelplanner.costing.application.PlanCostInputs.DayCost;
import com.aitravelplanner.costing.domain.CostCalculator;
import com.aitravelplanner.costing.domain.CostCalculator.DayDining;
import com.aitravelplanner.costing.domain.CostCalculator.Price;
import com.aitravelplanner.costing.domain.CostEstimate;
import com.aitravelplanner.costing.domain.CostEstimate.CostStatus;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.domain.StayChoices.LodgingOptions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-157 §10 TC-01 → TC-07 — xếp nơi ở theo ngân sách, tính bằng đúng công thức chi phí (10% dự phòng). */
class LodgingBudgetTest {

    static final UUID X = UUID.fromString("01900000-0000-7000-8000-000000000001");
    static final UUID Y = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final Price NONE = new Price(null, null);

    static Place lodging(UUID destination, int n, Long vnd, String rating, Interest... tags) {
        return new Place(UUID.fromString(String.format("01900000-0000-7000-8000-%012d", n)), destination,
                PlaceType.LODGING, "P" + n, null, List.of(tags), null, null, null,
                vnd == null ? null : new Place.PlacePrice(vnd, Place.DataStatus.KNOWN, Place.PriceUnit.PER_ROOM_NIGHT,
                        true, "test", Instant.EPOCH),
                rating == null ? null : new BigDecimal(rating), null, null, "test", Instant.EPOCH);
    }

    /** Chuyến chỉ có tiền phòng: {@code days} là điểm đến của từng ngày. */
    record Trip(List<UUID> days, int travelers, long budgetVnd) {

        CostEstimate cost(Map<UUID, Place> chosen) {
            Map<UUID, Price> prices = new HashMap<>();
            chosen.forEach((d, p) -> prices.put(d, PlanCostInputs.lodgingPrice(p)));
            return CostCalculator.calculate(PlanCostInputs.of(days.stream().map(d -> new DayCost(d, List.of())).toList(),
                    prices, days.stream().map(d -> DayDining.same(NONE)).toList(), travelers, budgetVnd, Set.of()),
                    Instant.EPOCH);
        }

        List<LodgingOptions> choose(Place... places) {
            List<UUID> destinations = days.stream().distinct().toList();
            return LodgingBudget.choose(StayChoices.rankedLodging(destinations, Arrays.asList(places),
                    List.of(Interest.RELAXATION)), days, chosen -> !cost(chosen).isOverBudget());
        }

        CostEstimate costOfFirst(List<LodgingOptions> options) {
            Map<UUID, Place> first = new HashMap<>();
            options.forEach(o -> first.put(o.destinationId(), o.choices().get(0)));
            return cost(first);
        }
    }

    static Trip trip(int days, int travelers, long budgetVnd) {
        return new Trip(java.util.Collections.nCopies(days, X), travelers, budgetVnd);
    }

    static List<String> names(LodgingOptions o) {
        return o.choices().stream().map(Place::name).toList();
    }

    @Test
    void tc01_withinBudgetFirst_keepsRatingOrder_thenOverBudget() {
        // 2 đêm × 1 phòng, còn 2.000.000 cho phòng (cộng 10% dự phòng = 2.200.000).
        List<LodgingOptions> r = trip(3, 2, 2_200_000L).choose(lodging(X, 1, 1_500_000L, "5.0"),
                lodging(X, 2, 900_000L, "4.0"), lodging(X, 3, 600_000L, "3.5"));

        assertThat(r).hasSize(1);
        assertThat(names(r.get(0))).containsExactly("P2", "P3", "P1");
    }

    @Test
    void tc01b_withinBudget_interestBeforeRating() {
        List<LodgingOptions> r = trip(2, 2, 5_000_000L).choose(lodging(X, 1, 900_000L, "5.0"),
                lodging(X, 2, 800_000L, "3.0", Interest.RELAXATION));

        assertThat(names(r.get(0))).containsExactly("P2", "P1");
    }

    @Test
    void tc02_exactlyBudgetFits_oneVndMoreDoesNot() {
        Place dear = lodging(X, 1, 1_000_000L, "5.0"); // 1 đêm: 1.000.000 + 100.000
        Place cheap = lodging(X, 2, 500_000L, "3.0");

        assertThat(names(trip(2, 2, 1_100_000L).choose(dear, cheap).get(0))).containsExactly("P1", "P2");
        assertThat(names(trip(2, 2, 1_099_999L).choose(dear, cheap).get(0))).containsExactly("P2", "P1");
    }

    @Test
    void tc03_noneFits_cheapestFirst_unpricedLast_overAmountKept() {
        Trip trip = trip(2, 2, 1_000_000L);

        List<LodgingOptions> r = trip.choose(lodging(X, 1, null, "5.0", Interest.RELAXATION),
                lodging(X, 2, 3_000_000L, "4.9"), lodging(X, 3, 1_800_000L, "3.0"));

        assertThat(names(r.get(0))).containsExactly("P3", "P2", "P1");
        assertThat(trip.costOfFirst(r).overBudgetVnd()).isEqualTo(980_000L);
    }

    @Test
    void tc04_noPrices_unchangedOrder_costUnknown() {
        Trip trip = trip(2, 2, 1_000_000L);

        List<LodgingOptions> r = trip.choose(lodging(X, 1, null, "4.0"), lodging(X, 2, null, "4.9"));

        assertThat(names(r.get(0))).containsExactly("P2", "P1");
        CostEstimate.CategoryCost lodging = trip.costOfFirst(r).categories().get(0);
        assertThat(lodging.amountVnd()).isNull();
        assertThat(lodging.status()).isEqualTo(CostStatus.UNKNOWN);
    }

    @Test
    void tc05_fiveTravelersThreeNights_nineRoomNights() {
        // 9 phòng-đêm: 1.200.000 ⇒ 11.880.000; 1.250.000 ⇒ 12.375.000.
        List<LodgingOptions> r = trip(4, 5, 11_880_000L).choose(lodging(X, 1, 1_250_000L, "5.0"),
                lodging(X, 2, 1_200_000L, "4.0"));

        assertThat(names(r.get(0))).containsExactly("P2", "P1");
    }

    @Test
    void tc06_dayTrip_keepsTask141Order() {
        List<LodgingOptions> r = trip(1, 2, 100_000L).choose(lodging(X, 1, 900_000L, "4.9"),
                lodging(X, 2, 300_000L, "4.0"), lodging(X, 3, null, "5.0"));

        assertThat(names(r.get(0))).containsExactly("P1", "P2", "P3");
    }

    @Test
    void tc06b_lastDestinationWithoutNight_keepsTask141Order() {
        // X 1 ngày (1 đêm), Y 1 ngày cuối (0 đêm): tiền phòng Y không tính nên không xếp lại.
        List<LodgingOptions> r = new Trip(List.of(X, Y), 2, 600_000L).choose(lodging(X, 1, 900_000L, "4.9"),
                lodging(X, 2, 500_000L, "4.0"), lodging(Y, 3, 2_000_000L, "4.9"), lodging(Y, 4, 300_000L, "4.0"));

        assertThat(names(r.get(0))).containsExactly("P2", "P1");
        assertThat(names(r.get(1))).containsExactly("P3", "P4");
    }

    @Test
    void tc07_twoDestinations_reservesCheapestForLater() {
        // 1 đêm mỗi nơi, còn 2.000.000 cho phòng. P1 vừa nếu xét một mình, nhưng cộng 700.000 của Y thì vượt.
        Trip trip = new Trip(List.of(X, Y, Y), 2, 2_200_000L);

        List<LodgingOptions> r = trip.choose(lodging(X, 1, 1_500_000L, "5.0"), lodging(X, 2, 800_000L, "3.0"),
                lodging(Y, 3, 1_200_000L, "4.0"), lodging(Y, 4, 700_000L, "3.0"));

        assertThat(names(r.get(0))).containsExactly("P2", "P1");
        assertThat(names(r.get(1))).containsExactly("P3", "P4");
        assertThat(trip.costOfFirst(r).isOverBudget()).isFalse();
    }

    @Test
    void tc07b_laterDestinationWithoutPrices_countedAsUnknown() {
        List<LodgingOptions> r = new Trip(List.of(X, Y, Y), 2, 1_650_000L).choose(lodging(X, 1, 1_500_000L, "5.0"),
                lodging(X, 2, 800_000L, "3.0"), lodging(Y, 3, null, "4.0"));

        assertThat(names(r.get(0))).containsExactly("P1", "P2");
        assertThat(names(r.get(1))).containsExactly("P3");
    }

    @Test
    void cheapestBeyondTopThree_stillFound_atMostThreeReturned() {
        List<LodgingOptions> r = trip(2, 2, 550_000L).choose(lodging(X, 1, 900_000L, "4.9"),
                lodging(X, 2, 800_000L, "4.8"), lodging(X, 3, 700_000L, "4.7"), lodging(X, 4, 500_000L, null));

        assertThat(names(r.get(0))).containsExactly("P4", "P3", "P2");
    }
}
