package com.aitravelplanner.common.id;

import java.security.SecureRandom;
import java.util.UUID;

/**
 * Sinh UUIDv7 (RFC 9562) ở ứng dụng ({@code _conventions.md} §4, ADR-E02 Decision 2), không thêm thư viện.
 * 48 bit thời gian (ms) · version 7 · 12 bit bộ đếm tăng dần trong cùng ms · variant {@code 10} · 62 bit ngẫu nhiên.
 * Giá trị sinh liên tiếp trong một tiến trình luôn tăng dần.
 */
public final class UuidV7 {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int COUNTER_MAX = 0xFFF;

    private static long lastMillis = -1;
    private static int counter;

    private UuidV7() {
    }

    public static UUID next() {
        long millis;
        int seq;
        synchronized (UuidV7.class) {
            long now = System.currentTimeMillis();
            if (now > lastMillis) {
                lastMillis = now;
                counter = RANDOM.nextInt(COUNTER_MAX / 2);
            } else if (++counter > COUNTER_MAX) {
                lastMillis++;
                counter = 0;
            }
            millis = lastMillis;
            seq = counter;
        }
        long msb = (millis << 16) | (0x7L << 12) | (seq & COUNTER_MAX);
        long lsb = (RANDOM.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
        return new UUID(msb, lsb);
    }
}
