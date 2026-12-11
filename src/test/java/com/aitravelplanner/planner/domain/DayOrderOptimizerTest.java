package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.DayOrderOptimizer.Point;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** TASK-040 §10 TC-1 → TC-4c — sắp thứ tự trong buổi theo tổng quãng đường haversine (FR-T040-1, FR-T040-2). */
class DayOrderOptimizerTest {

    /** Một "đơn vị" = 0,01 độ kinh trên vĩ độ 16 (≈ 1,07 km); các điểm cùng vĩ độ nằm trên một đường thẳng. */
    static Point at(double units) {
        return new Point(16.0, 108.0 + units * 0.01);
    }

    static List<Point> line(double... units) {
        List<Point> out = new ArrayList<>();
        for (double u : units) {
            out.add(at(u));
        }
        return out;
    }

    @Test
    void tc1_fourPointsOnALine_aiInterleaved_sortedAlongLine() {
        // AI: 0, 3, 1, 2 (đơn vị) ⇒ 0, 1, 2, 3 ⇒ chỉ số 0, 2, 3, 1.
        assertThat(DayOrderOptimizer.order(line(0, 3, 1, 2), null)).containsExactly(0, 2, 3, 1);
    }

    @Test
    void tc2_equalTotal_keepsAiOrder() {
        // Hai điểm đối xứng qua điểm xuất phát: S→X→Y = S→Y→X.
        assertThat(DayOrderOptimizer.order(line(0, 1, -1), null)).containsExactly(0, 1, 2);
        assertThat(DayOrderOptimizer.order(line(0, -1, 1), null)).containsExactly(0, 1, 2);
    }

    @Test
    void tc3_missingCoordinate_keepsAiOrder() {
        List<Point> points = Arrays.asList(at(0), at(3), null, at(1));

        assertThat(DayOrderOptimizer.order(points, null)).containsExactly(0, 1, 2, 3);
        assertThat(DayOrderOptimizer.order(points, at(5))).containsExactly(0, 1, 2, 3);
    }

    @Test
    void tc4_afternoonFromLastMorningPlace_shortestFromStart_startNotInResult() {
        // Cuối buổi sáng ở 0; buổi chiều AI trả 3, 1, 2 ⇒ 1, 2, 3.
        assertThat(DayOrderOptimizer.order(line(3, 1, 2), at(0))).containsExactly(1, 2, 0);
    }

    @Test
    void tc4_withStart_twoPlacesStillReordered() {
        assertThat(DayOrderOptimizer.order(line(2, 1), at(0))).containsExactly(1, 0);
    }

    @Test
    void tc4b_permutationBeatsNearestNeighbour() {
        // S 0, A +1, C +3, B −1,5; AI trả S, A, C, B. Láng giềng gần nhất: S, A, C, B (7,5); tối ưu: S, B, A, C (6).
        assertThat(DayOrderOptimizer.order(line(0, 1, 3, -1.5), null)).containsExactly(0, 3, 1, 2);
    }

    @Test
    void tc4b_fivePlaces_stillPermutation() {
        // 5 điểm: S 0, A +1, C +3, D +4, B −1,5 ⇒ tối ưu S, B, A, C, D.
        assertThat(DayOrderOptimizer.order(line(0, 1, 3, 4, -1.5), null)).containsExactly(0, 4, 1, 2, 3);
    }

    @Test
    void tc4c_moreThanFive_nearestNeighbourFromFirstAiPlace() {
        // S 0, B −1,5, F +6, A +1, E +5, C +3, D +4. Láng giềng gần nhất: S, A, C, D, E, F, B (13,5);
        // tối ưu S, B, A, C, D, E, F (9) không được chọn vì buổi có 7 điểm.
        assertThat(DayOrderOptimizer.order(line(0, -1.5, 6, 1, 5, 3, 4), null))
                .containsExactly(0, 3, 5, 6, 4, 2, 1);
    }

    @Test
    void tc4c_nearestNeighbourTie_keepsAiOrder() {
        // Từ S: −1 và +1 cách bằng nhau ⇒ đi tới điểm AI đặt trước (+1, chỉ số 1).
        assertThat(DayOrderOptimizer.order(line(0, 1, -1, 4, 5, 6), null)).containsExactly(0, 1, 2, 3, 4, 5);
    }

    @Test
    void noStart_twoOrFewerPlaces_unchanged() {
        assertThat(DayOrderOptimizer.order(line(5, 1), null)).containsExactly(0, 1);
        assertThat(DayOrderOptimizer.order(line(5), null)).containsExactly(0);
        assertThat(DayOrderOptimizer.order(List.of(), at(0))).isEmpty();
    }

    @Test
    void sameInput_sameOutput() {
        List<Point> points = line(0, 4, 2, 1, 3);
        assertThat(DayOrderOptimizer.order(points, at(-1))).isEqualTo(DayOrderOptimizer.order(points, at(-1)));
    }

    @Test
    void meters_oneDegreeLatitude_about111km() {
        assertThat(DayOrderOptimizer.meters(new Point(16.0, 108.0), new Point(17.0, 108.0)))
                .isCloseTo(111_195, within(100.0));
        assertThat(DayOrderOptimizer.meters(at(0), at(0))).isZero();
    }

    @Test
    void pathMeters_sumsConsecutivePairs_skipsMissing() {
        double unit = DayOrderOptimizer.meters(at(0), at(1));

        assertThat(DayOrderOptimizer.pathMeters(line(0, 2, 1))).isCloseTo(3 * unit, within(1.0));
        assertThat(DayOrderOptimizer.pathMeters(Arrays.asList(at(0), null, at(3)))).isZero();
        assertThat(DayOrderOptimizer.pathMeters(List.of())).isZero();
    }
}
