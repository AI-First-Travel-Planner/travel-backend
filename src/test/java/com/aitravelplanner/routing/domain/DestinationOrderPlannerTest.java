package com.aitravelplanner.routing.domain;

import com.aitravelplanner.routing.domain.DestinationOrderPlanner.Leg;
import com.aitravelplanner.routing.domain.DestinationOrderPlanner.Pair;
import com.aitravelplanner.routing.domain.DestinationOrderPlanner.Result;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * TASK-035 §10 TC-01 → TC-07 — chọn thứ tự theo bảng phút của một phương tiện (ADR-E05 sửa 09/12/2026 lần 2 S18);
 * TASK-173 §10 TC-01 → TC-03 — số phút từng chặng.
 */
class DestinationOrderPlannerTest {

    static final UUID HN = UUID.fromString("01900000-0000-7000-8000-000000000001");
    static final UUID DN = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final UUID HA = UUID.fromString("01900000-0000-7000-8000-000000000003");
    static final UUID DL = UUID.fromString("01900000-0000-7000-8000-000000000004");
    static final UUID HCM = UUID.fromString("01900000-0000-7000-8000-000000000005");

    static Map<Pair, Integer> table(Object... triples) {
        Map<Pair, Integer> m = new HashMap<>();
        for (int i = 0; i < triples.length; i += 3) {
            m.put(new Pair((UUID) triples[i], (UUID) triples[i + 1]), (Integer) triples[i + 2]);
        }
        return m;
    }

    /** Bảng máy bay đủ hai chiều của TC-01. */
    static Map<Pair, Integer> planeTriangle() {
        return table(HN, DN, 80, DN, HCM, 85, HN, HCM, 130, HCM, DN, 85, DN, HN, 80, HCM, HN, 130);
    }

    @Test
    void tc01_suggestsShorterOrder() {
        Result r = DestinationOrderPlanner.plan(List.of(HN, HCM, DN), planeTriangle());

        assertThat(r.sufficient()).isTrue();
        assertThat(r.inputOrder()).containsExactly(HN, HCM, DN);
        assertThat(r.inputTotalMinutes()).isEqualTo(215);
        assertThat(r.suggestedOrder()).containsExactly(HN, DN, HCM);
        assertThat(r.suggestedTotalMinutes()).isEqualTo(165);
    }

    @Test
    void tc02_keepsInputWhenAlreadyShortest() {
        Result r = DestinationOrderPlanner.plan(List.of(HN, DN, HCM), planeTriangle());

        assertThat(r.suggestedOrder()).containsExactly(HN, DN, HCM);
        assertThat(r.inputTotalMinutes()).isEqualTo(165);
        assertThat(r.suggestedTotalMinutes()).isEqualTo(165);
    }

    @Test
    void tc03_tieAmongOthersTakesFirstPermutationOfInputPositions() {
        // Input HN,DN,HA = 100 + 100 = 200. Theo vị trí: [0,2,1] HN,HA,DN = 50 + 60 = 110 · [1,2,0] DN,HA,HN =
        // 100 + 10 = 110 · [2,0,1] HA,HN,DN = 10 + 100 = 110; các hoán vị còn lại thiếu cặp ⇒ lấy HN,HA,DN.
        Map<Pair, Integer> m = table(HN, DN, 100, DN, HA, 100, HN, HA, 50, HA, DN, 60, HA, HN, 10);
        Result r = DestinationOrderPlanner.plan(List.of(HN, DN, HA), m);

        assertThat(r.suggestedOrder()).containsExactly(HN, HA, DN);
        assertThat(r.suggestedTotalMinutes()).isEqualTo(110);
    }

    @Test
    void tc04_equalTotalKeepsInput() {
        Map<Pair, Integer> m = table(HN, DN, 50, DN, HN, 50);
        Result r = DestinationOrderPlanner.plan(List.of(DN, HN), m);

        assertThat(r.suggestedOrder()).containsExactly(DN, HN);
        assertThat(r.inputTotalMinutes()).isEqualTo(50);
        assertThat(r.suggestedTotalMinutes()).isEqualTo(50);
    }

    @Test
    void tc05_inputMissingPairIsInsufficient() {
        Map<Pair, Integer> m = table(DN, HN, 900, HN, DN, 900);
        Result r = DestinationOrderPlanner.plan(List.of(HN, HCM, DN), m);

        assertThat(r.sufficient()).isFalse();
        assertThat(r.suggestedOrder()).isNull();
        assertThat(r.inputTotalMinutes()).isNull();
        assertThat(r.suggestedTotalMinutes()).isNull();
        assertThat(r.usedPairs()).isEmpty();
    }

    @Test
    void tc06_permutationWithMissingPairIsSkipped() {
        // Input HN,DN,HCM đủ (100+100). Hoán vị HN,HCM,DN sẽ ngắn hơn nhưng thiếu HN→HCM ⇒ bị bỏ.
        Map<Pair, Integer> m = table(HN, DN, 100, DN, HCM, 100, HCM, DN, 1);
        Result r = DestinationOrderPlanner.plan(List.of(HN, DN, HCM), m);

        assertThat(r.suggestedOrder()).containsExactly(HN, DN, HCM);
        assertThat(r.suggestedTotalMinutes()).isEqualTo(200);
    }

    @Test
    void tc07_fiveDestinationsMatchesBruteForceAndCountsOneDirectionOnly() {
        List<UUID> all = List.of(HN, DN, HA, DL, HCM);
        Map<Pair, Integer> m = new HashMap<>();
        int seed = 7;
        for (UUID a : all) {
            for (UUID b : all) {
                if (!a.equals(b)) {
                    seed = (seed * 31 + 17) % 997;
                    m.put(new Pair(a, b), 30 + seed);
                }
            }
        }
        List<UUID> input = List.of(HCM, HA, HN, DL, DN);
        Result r = DestinationOrderPlanner.plan(input, m);

        int best = Integer.MAX_VALUE;
        for (List<UUID> p : permutations(all)) {
            int t = 0;
            for (int i = 1; i < p.size(); i++) {
                t += m.get(new Pair(p.get(i - 1), p.get(i)));
            }
            best = Math.min(best, t);
        }
        assertThat(r.suggestedTotalMinutes()).isEqualTo(best);
        int check = 0;
        for (int i = 1; i < r.suggestedOrder().size(); i++) {
            check += m.get(new Pair(r.suggestedOrder().get(i - 1), r.suggestedOrder().get(i)));
        }
        assertThat(check).isEqualTo(best);
        assertThat(r.suggestedOrder()).containsExactlyInAnyOrderElementsOf(input);
    }

    @Test
    void task173_tc01_legsOfBothOrders() {
        Result r = DestinationOrderPlanner.plan(List.of(HN, HCM, DN), planeTriangle());

        assertThat(r.inputLegs()).containsExactly(new Leg(HN, HCM, 130), new Leg(HCM, DN, 85));
        assertThat(r.suggestedLegs()).containsExactly(new Leg(HN, DN, 80), new Leg(DN, HCM, 85));
    }

    @Test
    void task173_tc02_missingPairIsNullOnlyAtThatLeg() {
        // Chỉ có chiều ĐN → HCM; chặng HCM → ĐN vẫn thiếu, không lấy chiều ngược lại.
        Result r = DestinationOrderPlanner.plan(List.of(HN, HCM, DN), table(HN, HCM, 130, DN, HCM, 85));

        assertThat(r.sufficient()).isFalse();
        assertThat(r.inputLegs()).containsExactly(new Leg(HN, HCM, 130), new Leg(HCM, DN, null));
        assertThat(r.suggestedLegs()).isNull();
    }

    @Test
    void task173_tc03_emptyTableKeepsAllLegs() {
        Result r = DestinationOrderPlanner.plan(List.of(HN, DL), Map.of());

        assertThat(r.inputLegs()).containsExactly(new Leg(HN, DL, null));
        assertThat(r.suggestedLegs()).isNull();
    }

    static List<List<UUID>> permutations(List<UUID> items) {
        if (items.size() <= 1) {
            return List.of(items);
        }
        List<List<UUID>> out = new ArrayList<>();
        for (UUID first : items) {
            List<UUID> rest = new ArrayList<>(items);
            rest.remove(first);
            for (List<UUID> p : permutations(rest)) {
                List<UUID> l = new ArrayList<>();
                l.add(first);
                l.addAll(p);
                out.add(l);
            }
        }
        return out;
    }
}
