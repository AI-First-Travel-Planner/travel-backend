package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.OptionDiversity.DayTarget;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-139 §10 TC-01 → TC-04 — dùng lại địa điểm giữa các phương án, đủ địa điểm, số nhịp có thể đạt. */
class OptionDiversityTest {

    static final UUID X = new UUID(1, 1);
    static final UUID Y = new UUID(1, 2);
    static final List<Integer> FULL_DAY = List.of(4, 3, 2);

    /** Địa điểm {@code from}…{@code to}. */
    static Set<UUID> places(int from, int to) {
        return IntStream.rangeClosed(from, to).mapToObj(n -> new UUID(0, n)).collect(Collectors.toSet());
    }

    static List<DayTarget> days(UUID destination, int count) {
        return Collections.nCopies(count, new DayTarget(destination, FULL_DAY));
    }

    static List<DayTarget> join(List<DayTarget> a, List<DayTarget> b) {
        return Stream.concat(a.stream(), b.stream()).toList();
    }

    @Test
    void tc01_eightAndFour_twoCommon_noPair_threeCommon_onePair() {
        assertThat(OptionDiversity.reusingPairs(List.of(places(1, 8), places(7, 10)))).isZero();
        assertThat(OptionDiversity.reusingPairs(List.of(places(1, 8), places(6, 9)))).isEqualTo(1);
    }

    @Test
    void tc02_threePlacesInSmaller_oneCommon_noPair_twoCommon_onePair() {
        assertThat(OptionDiversity.reusingPairs(List.of(places(1, 5), places(5, 7)))).isZero();
        assertThat(OptionDiversity.reusingPairs(List.of(places(1, 5), places(4, 6)))).isEqualTo(1);
    }

    @Test
    void sparserInsideDenser_everyPairCounted_singleOrEmptyOption_none() {
        assertThat(OptionDiversity.reusingPairs(List.of(places(1, 4), places(1, 3), places(1, 2)))).isEqualTo(3);
        assertThat(OptionDiversity.reusingPairs(List.of(places(1, 4)))).isZero();
        assertThat(OptionDiversity.reusingPairs(List.of(places(1, 4), Set.of()))).isZero();
        assertThat(OptionDiversity.reusingPairs(List.of())).isZero();
    }

    /** FR-T139-6: {1, 2} và {2, 3, 4}. */
    @Test
    void addingPlace_countsAfterAdding_onlyPlaceOfOtherOptionMatters() {
        Set<UUID> own = places(1, 2);
        Set<UUID> other = places(2, 4);

        assertThat(OptionDiversity.wouldReuseMoreThanHalf(own, other, new UUID(0, 3))).isTrue();
        assertThat(OptionDiversity.wouldReuseMoreThanHalf(own, other, new UUID(0, 9))).isFalse();
        assertThat(OptionDiversity.wouldReuseMoreThanHalf(own, other, new UUID(0, 2))).isFalse();
        // {1, 9} và {2, 3, 4} chưa chung nơi nào: thêm 3 thì chung 1 trong 3.
        assertThat(OptionDiversity.wouldReuseMoreThanHalf(Set.of(new UUID(0, 1), new UUID(0, 9)), other,
                new UUID(0, 3))).isFalse();
    }

    @Test
    void tc03_fiveFullDays_28Enough_27Not() {
        assertThat(OptionDiversity.enoughPlaces(days(X, 5), Map.of(X, 28))).isTrue();
        assertThat(OptionDiversity.enoughPlaces(days(X, 5), Map.of(X, 27))).isFalse();
    }

    @Test
    void tc04_oneDestinationOneShort_notEnough() {
        // 2 ngày cần 8 + 3 = 11, 1 ngày cần 4 + 2 = 6; địa điểm dư ở điểm đến này không bù cho điểm đến kia.
        List<DayTarget> days = join(days(X, 2), days(Y, 1));

        assertThat(OptionDiversity.enoughPlaces(days, Map.of(X, 11, Y, 6))).isTrue();
        assertThat(OptionDiversity.enoughPlaces(days, Map.of(X, 30, Y, 5))).isFalse();
        assertThat(OptionDiversity.enoughPlaces(days, Map.of(X, 30))).isFalse();
    }

    /** §6.3: 1 ngày thường cần 4 nơi cho nhịp dày, 3 cho nhịp vừa. */
    @Test
    void reachablePaces_dependOnUsablePlaces() {
        assertThat(OptionDiversity.reachablePaces(days(X, 1), Map.of(X, 4))).isEqualTo(3);
        assertThat(OptionDiversity.reachablePaces(days(X, 1), Map.of(X, 3))).isEqualTo(2);
        assertThat(OptionDiversity.reachablePaces(days(X, 1), Map.of(X, 2))).isEqualTo(1);
        assertThat(OptionDiversity.reachablePaces(days(X, 1), Map.of())).isEqualTo(1);
    }

    @Test
    void reachablePaces_surplusOfOneDestinationNotUsedForOther() {
        // Nhịp dày cần 7 trong 8 nơi: điểm đến X chỉ góp được 4 dù có 30.
        List<DayTarget> days = join(days(X, 1), days(Y, 1));

        assertThat(OptionDiversity.reachablePaces(days, Map.of(X, 30, Y, 3))).isEqualTo(3);
        assertThat(OptionDiversity.reachablePaces(days, Map.of(X, 30, Y, 2))).isEqualTo(2);
    }

    @Test
    void reachablePaces_sameTargetAsSparserPace_notCounted() {
        DayTarget halfRetained = new DayTarget(X, List.of(1, 0, 0));
        DayTarget shortDay = new DayTarget(X, List.of(1, 1, 1));

        assertThat(OptionDiversity.reachablePaces(List.of(halfRetained), Map.of(X, 30))).isEqualTo(2);
        assertThat(OptionDiversity.reachablePaces(List.of(shortDay), Map.of(X, 30))).isEqualTo(1);
    }
}
