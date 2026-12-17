package com.aitravelplanner.community;

import com.aitravelplanner.community.application.PairLock;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-047 · FR-T047-4 · TC-06 — khoá theo cặp không phụ thuộc thứ tự. */
class PairLockTest {

    private static final UUID A = UUID.fromString("01900000-0000-7000-8000-0000000a0001");
    private static final UUID B = UUID.fromString("01900000-0000-7000-8000-0000000a0002");
    private static final UUID C = UUID.fromString("01900000-0000-7000-8000-0000000a0003");

    @Test
    void sameKeyForBothOrders() {
        assertThat(PairLock.key(A, B)).isEqualTo(PairLock.key(B, A));
    }

    @Test
    void differentPairsGiveDifferentKeys() {
        assertThat(PairLock.key(A, B)).isNotEqualTo(PairLock.key(A, C));
        assertThat(PairLock.key(A, C)).isNotEqualTo(PairLock.key(B, C));
    }

    @Test
    void stableAcrossCalls() {
        assertThat(PairLock.key(A, B)).isEqualTo(PairLock.key(A, B));
    }
}
