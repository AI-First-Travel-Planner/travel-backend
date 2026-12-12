package com.aitravelplanner.planner.domain;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-041 §10 TC-1 → TC-4 — đo độ giống nhau giữa các phương án (FR-T041-1, FR-T041-2). */
class OptionDiversityTest {

    static final UUID A = new UUID(0, 1);
    static final UUID B = new UUID(0, 2);
    static final UUID C = new UUID(0, 3);
    static final UUID D = new UUID(0, 4);
    static final UUID E = new UUID(0, 5);
    static final UUID X = new UUID(1, 1);
    static final UUID Y = new UUID(1, 2);

    @Test
    void tc1_sameSet_onePair() {
        assertThat(OptionDiversity.similarPairs(List.of(Set.of(A, B, C, D), Set.of(D, C, B, A)))).isEqualTo(1);
    }

    @Test
    void tc2_twoDifferent_onePair() {
        assertThat(OptionDiversity.similarPairs(List.of(Set.of(A, B, C, D), Set.of(A, B, C, E)))).isEqualTo(1);
    }

    @Test
    void tc3_threeDifferent_noPair() {
        assertThat(OptionDiversity.similarPairs(List.of(Set.of(A, B, C, D), Set.of(A, B, E)))).isZero();
    }

    @Test
    void threeSameSets_threePairs_singleOption_none() {
        Set<UUID> s = Set.of(A, B, C);
        assertThat(OptionDiversity.similarPairs(List.of(s, s, s))).isEqualTo(3);
        assertThat(OptionDiversity.similarPairs(List.of(s))).isZero();
        assertThat(OptionDiversity.similarPairs(List.of())).isZero();
    }

    @Test
    void tc4_oneDestinationBelowTwiceDaysPlusTwo_notEnough() {
        assertThat(OptionDiversity.enoughPlaces(Map.of(X, 2, Y, 1), Map.of(X, 6, Y, 3))).isFalse();
        assertThat(OptionDiversity.enoughPlaces(Map.of(X, 2, Y, 1), Map.of(X, 6, Y, 4))).isTrue();
        assertThat(OptionDiversity.enoughPlaces(Map.of(X, 2, Y, 1), Map.of(X, 6))).isFalse();
    }
}
