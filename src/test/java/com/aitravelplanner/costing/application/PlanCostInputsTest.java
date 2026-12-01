package com.aitravelplanner.costing.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.costing.application.PlanCostInputs.DayCost;
import com.aitravelplanner.costing.domain.CostCalculator.CostInput;
import com.aitravelplanner.costing.domain.CostCalculator.LodgingStay;
import com.aitravelplanner.costing.domain.CostCalculator.Price;
import com.aitravelplanner.costing.domain.CostEstimate.Source;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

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
        assertThat(in.diningByDay()).hasSize(3).allSatisfy(p -> assertThat(p.amountVnd()).isNull());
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
}
