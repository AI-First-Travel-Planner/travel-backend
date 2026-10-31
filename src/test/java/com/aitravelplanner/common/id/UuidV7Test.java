package com.aitravelplanner.common.id;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-003 · UUIDv7 theo RFC 9562, tăng dần trong một tiến trình. */
class UuidV7Test {

    @Test
    void hasVersion7AndRfcVariant() {
        UUID id = UuidV7.next();
        assertThat(id.version()).isEqualTo(7);
        assertThat(id.variant()).isEqualTo(2);
    }

    @Test
    void embedsCurrentTimestamp() {
        long before = System.currentTimeMillis();
        UUID id = UuidV7.next();
        long after = System.currentTimeMillis();
        long millis = id.getMostSignificantBits() >>> 16;
        // Bộ đếm tràn trong cùng ms có thể đẩy mốc thời gian lên trước đồng hồ vài ms.
        assertThat(millis).isBetween(before, after + 50);
    }

    @Test
    void consecutiveValuesAreStrictlyIncreasing() {
        UUID previous = UuidV7.next();
        for (int i = 0; i < 10_000; i++) {
            UUID next = UuidV7.next();
            assertThat(next.getMostSignificantBits()).isGreaterThan(previous.getMostSignificantBits());
            previous = next;
        }
    }
}
