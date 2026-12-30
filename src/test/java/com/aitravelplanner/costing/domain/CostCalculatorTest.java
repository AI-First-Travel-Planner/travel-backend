package com.aitravelplanner.costing.domain;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.costing.domain.CostCalculator.CostInput;
import com.aitravelplanner.costing.domain.CostCalculator.LodgingStay;
import com.aitravelplanner.costing.domain.CostCalculator.Price;
import com.aitravelplanner.costing.domain.CostEstimate.CategoryCost;
import com.aitravelplanner.costing.domain.CostEstimate.CostCategory;
import com.aitravelplanner.costing.domain.CostEstimate.CostStatus;
import com.aitravelplanner.costing.domain.CostEstimate.Source;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-010 · FR-T010-1 → FR-T010-4 · AC-BE-30.x, 31.x · {@code itinerary-api.md} §3.8. */
class CostCalculatorTest {

    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final UUID HOI_AN = UUID.fromString("01900000-0000-7000-8000-000000000003");
    static final Instant NOW = Instant.parse("2026-10-26T07:05:30Z");
    static final Source PLACE_DATA = new Source("Nguồn dữ liệu địa điểm", Instant.parse("2026-10-20T00:00:00Z"));
    static final Source ROUTES = new Source("Dịch vụ tuyến đường", null);
    static final Set<TransportMode> TAXI = Set.of(TransportMode.TAXI_RIDE_HAILING, TransportMode.WALKING);

    static Price vnd(long amount) {
        return new Price(amount, PLACE_DATA);
    }

    /** Mỗi ngày một quán cho cả trưa, tối, sáng (TASK-080: cùng kết quả như "giá × 3 bữa"). */
    static List<CostCalculator.DayDining> same(Price... perDay) {
        return java.util.Arrays.stream(perDay).map(CostCalculator.DayDining::same).toList();
    }

    static Price missing() {
        return new Price(null, PLACE_DATA);
    }

    static Price leg(long amount) {
        return new Price(amount, ROUTES);
    }

    /** Ví dụ contract §3.8: một điểm đến, 3 người, 3 ngày, phòng 600.000, ăn 80.000/ngày, một vé thiếu giá. */
    static CostInput contractExample() {
        return new CostInput(3, 3, 10_000_000L,
                List.of(new LodgingStay(DA_NANG, 3, vnd(600_000))),
                same(vnd(80_000), vnd(80_000), vnd(80_000)),
                List.of(vnd(120_000), missing()),
                List.of(leg(500_000), leg(250_000)),
                TAXI);
    }

    static CategoryCost category(CostEstimate e, CostCategory c) {
        return e.categories().stream().filter(x -> x.category() == c).findFirst().orElseThrow();
    }

    @Test
    void contractExample_eachCategoryAndTotal6237000() {
        CostEstimate e = CostCalculator.calculate(contractExample(), NOW);

        assertThat(e.categories()).extracting(CategoryCost::category).containsExactly(
                CostCategory.LODGING, CostCategory.DINING, CostCategory.ATTRACTION_TICKETS, CostCategory.TRANSPORT,
                CostCategory.PARKING, CostCategory.CONTINGENCY);
        assertThat(category(e, CostCategory.LODGING)).isEqualTo(
                new CategoryCost(CostCategory.LODGING, 2_400_000L, CostStatus.KNOWN, true, List.of(PLACE_DATA)));
        assertThat(category(e, CostCategory.DINING)).isEqualTo(
                new CategoryCost(CostCategory.DINING, 2_160_000L, CostStatus.KNOWN, true, List.of(PLACE_DATA)));
        assertThat(category(e, CostCategory.ATTRACTION_TICKETS)).isEqualTo(new CategoryCost(
                CostCategory.ATTRACTION_TICKETS, 360_000L, CostStatus.PARTIAL, false, List.of(PLACE_DATA)));
        assertThat(category(e, CostCategory.TRANSPORT)).isEqualTo(
                new CategoryCost(CostCategory.TRANSPORT, 750_000L, CostStatus.KNOWN, false, List.of(ROUTES)));
        assertThat(category(e, CostCategory.PARKING)).isEqualTo(
                new CategoryCost(CostCategory.PARKING, null, CostStatus.NOT_APPLICABLE, false, List.of()));
        assertThat(category(e, CostCategory.CONTINGENCY)).isEqualTo(
                new CategoryCost(CostCategory.CONTINGENCY, 567_000L, CostStatus.KNOWN, false, List.of()));

        assertThat(e.isEstimate()).isTrue();
        assertThat(e.totalVnd()).isEqualTo(6_237_000L);
        assertThat(e.budgetVnd()).isEqualTo(10_000_000L);
        assertThat(e.isOverBudget()).isFalse();
        assertThat(e.overBudgetVnd()).isZero();
        assertThat(e.isIncomplete()).isTrue();
        assertThat(e.notIncluded()).containsExactly(CostCategory.ATTRACTION_TICKETS);
        assertThat(e.travelerCountUsed()).isEqualTo(3);
        assertThat(e.isTravelerCountAssumed()).isFalse();
        assertThat(e.calculatedAt()).isEqualTo(NOW);
    }

    @Test
    void enumValuesMatchContract() {
        assertThat(CostCategory.ATTRACTION_TICKETS.value()).isEqualTo("attraction_tickets");
        assertThat(CostCategory.CONTINGENCY.value()).isEqualTo("contingency");
        assertThat(CostStatus.NOT_APPLICABLE.value()).isEqualTo("not_applicable");
        assertThat(CostStatus.PARTIAL.value()).isEqualTo("partial");
    }

    @Test
    void contingency_roundsUpToNextThousand() {
        assertThat(CostCalculator.contingencyOf(5_670_000L)).isEqualTo(567_000L);
        assertThat(CostCalculator.contingencyOf(5_671_500L)).isEqualTo(568_000L);
        assertThat(CostCalculator.contingencyOf(5_670_001L)).isEqualTo(568_000L);
        assertThat(CostCalculator.contingencyOf(0L)).isZero();
    }

    @Test
    void travelerCountNull_assumesOnePerson() {
        CostInput in = new CostInput(2, null, 10_000_000L,
                List.of(new LodgingStay(DA_NANG, 2, vnd(600_000))),
                same(vnd(80_000), vnd(80_000)), List.of(vnd(100_000)), List.of(), TAXI);

        CostEstimate e = CostCalculator.calculate(in, NOW);

        assertThat(e.travelerCountUsed()).isEqualTo(1);
        assertThat(e.isTravelerCountAssumed()).isTrue();
        // 1 phòng × 1 đêm; ăn 2 ngày × 80.000 × 1 người × 3 bữa; vé 100.000 × 1.
        assertThat(category(e, CostCategory.LODGING).amountVnd()).isEqualTo(600_000L);
        assertThat(category(e, CostCategory.DINING).amountVnd()).isEqualTo(480_000L);
        assertThat(category(e, CostCategory.ATTRACTION_TICKETS).amountVnd()).isEqualTo(100_000L);
    }

    @Test
    void overBudget_overBudgetVndIsDifference() {
        // Tổng = 2.400.000 + 2.160.000 + 360.000 + 750.000 + 567.000 = 6.237.000.
        CostInput base = contractExample();
        CostInput in = new CostInput(base.calendarDays(), base.travelerCount(), 6_000_000L, base.lodging(),
                base.diningByDay(), base.attractionTickets(), base.intracityLegs(), base.transportModes());

        CostEstimate e = CostCalculator.calculate(in, NOW);

        assertThat(e.isOverBudget()).isTrue();
        assertThat(e.overBudgetVnd()).isEqualTo(237_000L);
    }

    @Test
    void budgetEqualToTotal_notOverBudget() {
        CostInput base = contractExample();
        CostInput in = new CostInput(base.calendarDays(), base.travelerCount(), 6_237_000L, base.lodging(),
                base.diningByDay(), base.attractionTickets(), base.intracityLegs(), base.transportModes());

        CostEstimate e = CostCalculator.calculate(in, NOW);

        assertThat(e.isOverBudget()).isFalse();
        assertThat(e.overBudgetVnd()).isZero();
    }

    @Test
    void categoryWithNothingKnown_amountNullStatusUnknown_neverZero() {
        CostInput in = new CostInput(2, 2, 10_000_000L,
                List.of(new LodgingStay(DA_NANG, 2, missing())),
                same(missing(), missing()), List.of(), List.of(new Price(null, ROUTES)), TAXI);

        CostEstimate e = CostCalculator.calculate(in, NOW);

        assertThat(category(e, CostCategory.LODGING).amountVnd()).isNull();
        assertThat(category(e, CostCategory.LODGING).status()).isEqualTo(CostStatus.UNKNOWN);
        assertThat(category(e, CostCategory.LODGING).basedOnTopChoice()).isTrue();
        assertThat(category(e, CostCategory.DINING).status()).isEqualTo(CostStatus.UNKNOWN);
        assertThat(category(e, CostCategory.TRANSPORT).status()).isEqualTo(CostStatus.UNKNOWN);
        assertThat(category(e, CostCategory.TRANSPORT).amountVnd()).isNull();
        assertThat(e.notIncluded()).containsExactly(CostCategory.LODGING, CostCategory.DINING, CostCategory.TRANSPORT);
        assertThat(e.totalVnd()).isZero();
        assertThat(e.isIncomplete()).isTrue();
    }

    @Test
    void lodging_nightsPerDestination_lastDestinationMinusOne() {
        // 2 người ⇒ 1 phòng. Đà Nẵng 2 ngày ⇒ 2 đêm × 500.000; Hội An (cuối) 2 ngày ⇒ 1 đêm × 900.000.
        CostInput in = new CostInput(4, 2, 10_000_000L,
                List.of(new LodgingStay(DA_NANG, 2, vnd(500_000)), new LodgingStay(HOI_AN, 2, vnd(900_000))),
                same(vnd(50_000), vnd(50_000), vnd(60_000), vnd(60_000)), List.of(), List.of(), TAXI);

        CostEstimate e = CostCalculator.calculate(in, NOW);

        assertThat(category(e, CostCategory.LODGING).amountVnd()).isEqualTo(1_900_000L);
        // Ăn uống cộng theo từng ngày: (50.000 × 2 + 60.000 × 2) × 2 người × 3 bữa.
        assertThat(category(e, CostCategory.DINING).amountVnd()).isEqualTo(1_320_000L);
    }

    @Test
    void lodging_lastDestinationWithOneDay_hasNoNight_itsMissingPriceDoesNotCount() {
        CostInput in = new CostInput(3, 2, 10_000_000L,
                List.of(new LodgingStay(DA_NANG, 2, vnd(500_000)), new LodgingStay(HOI_AN, 1, missing())),
                same(vnd(50_000), vnd(50_000), vnd(50_000)), List.of(), List.of(), TAXI);

        CostEstimate e = CostCalculator.calculate(in, NOW);

        assertThat(category(e, CostCategory.LODGING).amountVnd()).isEqualTo(1_000_000L);
        assertThat(category(e, CostCategory.LODGING).status()).isEqualTo(CostStatus.KNOWN);
        assertThat(e.notIncluded()).isEmpty();
    }

    @Test
    void lodging_someDestinationMissingPrice_partial() {
        CostInput in = new CostInput(4, 3, 10_000_000L,
                List.of(new LodgingStay(DA_NANG, 2, vnd(500_000)), new LodgingStay(HOI_AN, 2, missing())),
                same(vnd(50_000), vnd(50_000), vnd(50_000), vnd(50_000)), List.of(), List.of(), TAXI);

        CostEstimate e = CostCalculator.calculate(in, NOW);

        // 3 người ⇒ 2 phòng × 2 đêm × 500.000; Hội An thiếu giá.
        assertThat(category(e, CostCategory.LODGING).amountVnd()).isEqualTo(2_000_000L);
        assertThat(category(e, CostCategory.LODGING).status()).isEqualTo(CostStatus.PARTIAL);
        assertThat(e.notIncluded()).containsExactly(CostCategory.LODGING);
    }

    @Test
    void oneDayTrip_noLodging_notApplicable() {
        CostInput in = new CostInput(1, 2, 1_000_000L, List.of(new LodgingStay(DA_NANG, 1, missing())),
                same(vnd(50_000)), List.of(), List.of(), TAXI);

        CostEstimate e = CostCalculator.calculate(in, NOW);

        assertThat(category(e, CostCategory.LODGING).status()).isEqualTo(CostStatus.NOT_APPLICABLE);
        assertThat(category(e, CostCategory.LODGING).amountVnd()).isNull();
        assertThat(e.notIncluded()).isEmpty();
    }

    @Test
    void personalVehicle_parkingUnknown_inNotIncluded() {
        CostInput base = contractExample();
        CostInput in = new CostInput(base.calendarDays(), base.travelerCount(), base.budgetVnd(), base.lodging(),
                same(vnd(80_000), vnd(80_000), vnd(80_000)), List.of(vnd(120_000)), base.intracityLegs(),
                Set.of(TransportMode.MOTORBIKE));

        CostEstimate e = CostCalculator.calculate(in, NOW);

        assertThat(category(e, CostCategory.PARKING))
                .isEqualTo(new CategoryCost(CostCategory.PARKING, null, CostStatus.UNKNOWN, false, List.of()));
        assertThat(e.notIncluded()).containsExactly(CostCategory.PARKING);
        assertThat(e.isIncomplete()).isTrue();
    }

    @Test
    void noTicketsAndNoLegs_knownZero() {
        CostInput in = new CostInput(1, 1, 1_000_000L, List.of(new LodgingStay(DA_NANG, 1, missing())),
                same(vnd(50_000)), List.of(), List.of(), TAXI);

        CostEstimate e = CostCalculator.calculate(in, NOW);

        assertThat(category(e, CostCategory.ATTRACTION_TICKETS).amountVnd()).isZero();
        assertThat(category(e, CostCategory.ATTRACTION_TICKETS).status()).isEqualTo(CostStatus.KNOWN);
        assertThat(e.totalVnd()).isEqualTo(150_000L + 15_000L);
    }

    @Test
    void sameInput_sameOutput() {
        assertThat(CostCalculator.calculate(contractExample(), NOW))
                .isEqualTo(CostCalculator.calculate(contractExample(), NOW));
    }

    @Test
    void lodgingDaysMustSumToCalendarDays_andDiningOnePricePerDay() {
        assertThatThrownBy(() -> new CostInput(3, 2, 1L, List.of(new LodgingStay(DA_NANG, 2, vnd(1))),
                same(vnd(1), vnd(1), vnd(1)), List.of(), List.of(), TAXI))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CostInput(3, 2, 1L, List.of(new LodgingStay(DA_NANG, 3, vnd(1))),
                same(vnd(1)), List.of(), List.of(), TAXI))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---- TASK-080: tiền ăn theo từng bữa ----

    static CostEstimate oneDay(int travelers, CostCalculator.DayDining day) {
        return CostCalculator.calculate(new CostInput(1, travelers, 10_000_000L,
                List.of(new LodgingStay(DA_NANG, 1, missing())), List.of(day), List.of(), List.of(), TAXI), NOW);
    }

    /** TASK-080 TC-05: 2 × (trưa 100.000 + tối 200.000 + sáng 100.000) = 800.000. */
    @Test
    void task080_tc05_lunchDinnerAndBreakfastAtLowerPrice() {
        CostEstimate e = oneDay(2, new CostCalculator.DayDining(vnd(100_000), vnd(200_000), true));

        assertThat(category(e, CostCategory.DINING)).isEqualTo(
                new CategoryCost(CostCategory.DINING, 800_000L, CostStatus.KNOWN, true, List.of(PLACE_DATA)));
    }

    /** TASK-080 TC-06: tối thiếu giá ⇒ 2 × (100.000 + 100.000) = 400.000 {@code partial}; cả hai thiếu ⇒ {@code unknown}. */
    @Test
    void task080_tc06_missingMealPrice_partialOrUnknown() {
        CategoryCost partial = category(oneDay(2, new CostCalculator.DayDining(vnd(100_000), missing(), true)),
                CostCategory.DINING);
        assertThat(partial.amountVnd()).isEqualTo(400_000L);
        assertThat(partial.status()).isEqualTo(CostStatus.PARTIAL);

        CategoryCost unknown = category(oneDay(2, new CostCalculator.DayDining(missing(), missing(), true)),
                CostCategory.DINING);
        assertThat(unknown.amountVnd()).isNull();
        assertThat(unknown.status()).isEqualTo(CostStatus.UNKNOWN);
    }

    /** TASK-080 AC: ngày cuối về 15:00 ⇒ không tính bữa tối; không bữa sáng ⇒ chỉ trưa + tối. */
    @Test
    void task080_mealOutsideDay_notCounted_noBreakfastFlag() {
        CategoryCost noDinner = category(oneDay(2, new CostCalculator.DayDining(vnd(100_000), null, true)),
                CostCategory.DINING);
        // 2 × (trưa 100.000 + sáng 100.000); không có bữa tối nên không phải partial.
        assertThat(noDinner.amountVnd()).isEqualTo(400_000L);
        assertThat(noDinner.status()).isEqualTo(CostStatus.KNOWN);

        CategoryCost noBreakfast = category(oneDay(1, new CostCalculator.DayDining(vnd(100_000), vnd(200_000),
                false)), CostCategory.DINING);
        assertThat(noBreakfast.amountVnd()).isEqualTo(300_000L);
    }

    /** TASK-192 §6.1: chỉ phần tham quan, một ngày. */
    static CategoryCost tickets(int travelers, List<Price> tickets, List<Long> budgets) {
        return category(CostCalculator.calculate(new CostInput(1, travelers, 1L,
                List.of(new LodgingStay(DA_NANG, 1, missing())), same(missing()), tickets, budgets, List.of(), TAXI), NOW),
                CostCategory.ATTRACTION_TICKETS);
    }

    @Test
    void task192_tc01_activityBudget_replacesTicket_notMultiplied() {
        assertThat(tickets(3, List.of(vnd(40_000), missing()), List.of())).isEqualTo(new CategoryCost(
                CostCategory.ATTRACTION_TICKETS, 120_000L, CostStatus.PARTIAL, false, List.of(PLACE_DATA)));
        assertThat(tickets(3, List.of(vnd(40_000)), List.of(450_000L))).isEqualTo(new CategoryCost(
                CostCategory.ATTRACTION_TICKETS, 570_000L, CostStatus.KNOWN, false, List.of(PLACE_DATA)));
        assertThat(tickets(3, List.of(missing()), List.of(450_000L))).isEqualTo(new CategoryCost(
                CostCategory.ATTRACTION_TICKETS, 450_000L, CostStatus.PARTIAL, false, List.of()));
    }

    @Test
    void task192_tc02_onlyBudgets_noSources_noActivity_unchanged() {
        assertThat(tickets(3, List.of(), List.of(450_000L, 50_000L))).isEqualTo(new CategoryCost(
                CostCategory.ATTRACTION_TICKETS, 500_000L, CostStatus.KNOWN, false, List.of()));
        assertThat(tickets(3, List.of(), List.of())).isEqualTo(new CategoryCost(
                CostCategory.ATTRACTION_TICKETS, 0L, CostStatus.KNOWN, false, List.of()));
    }
}
