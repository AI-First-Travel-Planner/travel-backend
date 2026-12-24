package com.aitravelplanner.costing.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.costing.application.PlanCostInputs.DayCost;
import com.aitravelplanner.costing.domain.CostCalculator;
import com.aitravelplanner.costing.domain.CostCalculator.CostInput;
import com.aitravelplanner.costing.domain.CostCalculator.LodgingStay;
import com.aitravelplanner.costing.domain.CostCalculator.Price;
import com.aitravelplanner.costing.domain.CostEstimate.Source;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlacePrice;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.Place.PriceUnit;
import com.aitravelplanner.costing.domain.MealSlots;
import com.aitravelplanner.planner.domain.DiningChoices;
import com.aitravelplanner.planner.domain.DiningRows;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-016 §6 — đầu vào chi phí dùng chung cho pipeline (TASK-011) và lịch trình đã lưu (FR-T016-4). */
class PlanCostInputsTest {

    static final UUID A = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final UUID B = UUID.fromString("01900000-0000-7000-8000-000000000003");
    static final Price T1 = new Price(120000L, new Source("s", null));
    static final Price T2 = new Price(null, new Source("s", null));
    static final Price T3 = new Price(50000L, new Source("s", null));

    @Test
    void lodgingPerDestinationRun_legsPerAdjacentPair_diningPerDay() {
        CostInput in = PlanCostInputs.of(List.of(new DayCost(A, List.of(T1)), new DayCost(A, List.of(T2, T3)),
                new DayCost(B, List.of())), 3, 5_000_000L, Set.of(TransportMode.MOTORBIKE));

        assertThat(in.calendarDays()).isEqualTo(3);
        assertThat(in.travelerCount()).isEqualTo(3);
        assertThat(in.budgetVnd()).isEqualTo(5_000_000L);
        assertThat(in.lodging()).extracting(LodgingStay::destinationId, LodgingStay::days)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(A, 2), org.assertj.core.groups.Tuple.tuple(B, 1));
        assertThat(in.lodging()).allSatisfy(l -> assertThat(l.roomPricePerNight().amountVnd()).isNull());
        assertThat(in.diningByDay()).hasSize(3).allSatisfy(p -> assertThat(p.lunch().amountVnd()).isNull());
        assertThat(in.attractionTickets()).containsExactly(T1, T2, T3);
        assertThat(in.intracityLegs()).hasSize(1).allSatisfy(p -> assertThat(p.amountVnd()).isNull());
        assertThat(in.transportModes()).containsExactly(TransportMode.MOTORBIKE);
    }

    @Test
    void travelerCountNull_staysNull_destinationReturn_newStay() {
        CostInput in = PlanCostInputs.of(List.of(new DayCost(A, List.of()), new DayCost(B, List.of()),
                new DayCost(A, List.of())), null, 1L, Set.of());
        assertThat(in.travelerCount()).isNull();
        assertThat(in.lodging()).extracting(LodgingStay::destinationId).containsExactly(A, B, A);
        assertThat(in.intracityLegs()).isEmpty();
    }

    static Place priced(PlaceType type, Long amount, DataStatus status, PriceUnit unit) {
        PlacePrice price = new PlacePrice(amount, status, unit, true, "nguồn giá", Instant.parse("2026-12-01T00:00:00Z"));
        return new Place(UUID.randomUUID(), A, type, "x", null, List.of(), null, null, null, price, null, null, null,
                "nguồn", Instant.EPOCH);
    }

    /** TASK-028 TC-06: giá lựa chọn hạng 1 đi vào lưu trú (theo điểm đến) và ăn uống (theo ngày). */
    @Test
    void tc06_topChoicePrices_feedLodgingAndDining() {
        Price room = PlanCostInputs.lodgingPrice(priced(PlaceType.LODGING, 500_000L, DataStatus.KNOWN,
                PriceUnit.PER_ROOM_NIGHT));
        Price meal = PlanCostInputs.diningPrice(priced(PlaceType.DINING, 100_000L, DataStatus.KNOWN,
                PriceUnit.PER_PERSON));
        assertThat(room.amountVnd()).isEqualTo(500_000L);
        assertThat(room.source().name()).isEqualTo("nguồn giá");
        assertThat(meal.amountVnd()).isEqualTo(100_000L);

        CostInput in = PlanCostInputs.of(List.of(new DayCost(A, List.of()), new DayCost(A, List.of()),
                new DayCost(B, List.of())), Map.of(A, room), Stream.of(meal, meal, PlanCostInputs.diningPrice(null))
                .map(CostCalculator.DayDining::same).toList(),
                2, 5_000_000L, Set.of());

        assertThat(in.lodging()).extracting(l -> l.roomPricePerNight().amountVnd()).containsExactly(500_000L, null);
        assertThat(in.diningByDay()).extracting(d -> d.lunch().amountVnd()).containsExactly(100_000L, 100_000L, null);
    }

    /** TASK-028 TC-07: sai đơn vị hoặc giá chưa biết ⇒ {@code Price(null)}, không đổi đơn vị, không dùng 0. */
    @Test
    void tc07_wrongUnitOrUnknown_isNull() {
        assertThat(PlanCostInputs.lodgingPrice(priced(PlaceType.LODGING, 300_000L, DataStatus.KNOWN,
                PriceUnit.PER_PERSON)).amountVnd()).isNull();
        assertThat(PlanCostInputs.diningPrice(priced(PlaceType.DINING, null, DataStatus.UNKNOWN,
                PriceUnit.PER_PERSON)).amountVnd()).isNull();
        assertThat(PlanCostInputs.diningPrice(priced(PlaceType.DINING, 90_000L, DataStatus.KNOWN,
                PriceUnit.PER_ROOM_NIGHT)).amountVnd()).isNull();
        assertThat(PlanCostInputs.lodgingPrice(null).amountVnd()).isNull();
    }

    static Place restaurant(String name, long price) {
        PlacePrice p = new PlacePrice(price, DataStatus.KNOWN, PriceUnit.PER_PERSON, true, "nguồn giá",
                Instant.parse("2026-12-01T00:00:00Z"));
        return new Place(UUID.randomUUID(), A, PlaceType.DINING, name, null, List.of(), null, null, null, p, null, null,
                null, "nguồn", Instant.EPOCH);
    }

    static ObjectNode row(Place place, String meal, Boolean selected) {
        ObjectNode r = JsonNodeFactory.instance.objectNode();
        if (meal != null) {
            r.put("meal", meal);
            r.put("isSelected", selected);
        }
        r.putObject("place").put("id", place.id().toString()).put("name", place.name());
        return r;
    }

    /**
     * TASK-080 TC-11: cùng một ngày dựng từ phương án (lựa chọn của code), từ lịch đã lưu và từ lịch lưu trước v0.13 ⇒
     * cùng đầu vào tiền ăn.
     */
    @Test
    void task080_tc11_sameDayFromPlanAndFromSavedRows_sameDiningInput() {
        Place lunch = restaurant("Quán trưa", 100_000L);
        Place dinner = restaurant("Quán tối", 200_000L);
        Place cafe = restaurant("Cà phê K", 50_000L);
        Map<UUID, Place> byId = Map.of(lunch.id(), lunch, dinner.id(), dinner, cafe.id(), cafe);
        List<DiningChoices.Choice> plan = List.of(new DiningChoices.Choice(DiningChoices.Meal.LUNCH, lunch, true),
                new DiningChoices.Choice(DiningChoices.Meal.DINNER, dinner, true),
                new DiningChoices.Choice(DiningChoices.Meal.CAFE, cafe, true));
        ArrayNode saved = JsonNodeFactory.instance.arrayNode().add(row(lunch, "lunch", true))
                .add(row(dinner, "dinner", true)).add(row(cafe, "cafe", true));
        ArrayNode legacy = JsonNodeFactory.instance.arrayNode().add(row(lunch, null, null))
                .add(row(dinner, null, null)).add(row(cafe, null, null));

        CostCalculator.DayDining fromPlan = PlanCostInputs.dining(MealSlots.ALL,
                DiningChoices.selected(plan, DiningChoices.Meal.LUNCH),
                DiningChoices.selected(plan, DiningChoices.Meal.DINNER));
        CostCalculator.DayDining fromSaved = fromRows(saved, byId);
        CostCalculator.DayDining fromLegacy = fromRows(legacy, byId);

        assertThat(fromPlan.lunch().amountVnd()).isEqualTo(100_000L);
        assertThat(fromPlan.dinner().amountVnd()).isEqualTo(200_000L);
        assertThat(fromSaved).isEqualTo(fromPlan);
        assertThat(fromLegacy).isEqualTo(fromPlan);
    }

    private static CostCalculator.DayDining fromRows(ArrayNode rows, Map<UUID, Place> byId) {
        JsonNode normalized = DiningRows.normalize(rows);
        return PlanCostInputs.dining(MealSlots.ALL, byId.get(DiningRows.selected(normalized, DiningChoices.Meal.LUNCH)),
                byId.get(DiningRows.selected(normalized, DiningChoices.Meal.DINNER)));
    }
}
