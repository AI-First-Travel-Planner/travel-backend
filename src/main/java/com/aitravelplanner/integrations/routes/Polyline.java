package com.aitravelplanner.integrations.routes;

import java.util.ArrayList;
import java.util.List;

/**
 * Encoded Polyline Algorithm (độ chính xác 1e-5 hoặc 1e-6). Valhalla trả 1e-6; contract dùng {@code polyline5}
 * ({@code route-api.md} §3.1) ⇒ đổi ở adapter (ADR-E05 sửa 08/12/2026 S5).
 */
public final class Polyline {

    private Polyline() {
    }

    /** Đổi đường vẽ 1e-6 sang 1e-5: giải mã, làm tròn từng toạ độ, mã hoá lại. */
    public static String polyline6To5(String polyline6) {
        List<long[]> points = decode(polyline6);
        if (points.isEmpty()) {
            throw new IllegalArgumentException("empty polyline");
        }
        List<long[]> rounded = new ArrayList<>(points.size());
        for (long[] p : points) {
            rounded.add(new long[]{Math.floorDiv(p[0] + 5, 10), Math.floorDiv(p[1] + 5, 10)});
        }
        return encode(rounded);
    }

    /** Giải mã thành cặp (lat, lng) ở đơn vị nguyên của độ chính xác gốc. */
    static List<long[]> decode(String encoded) {
        List<long[]> out = new ArrayList<>();
        int i = 0;
        long lat = 0;
        long lng = 0;
        while (i < encoded.length()) {
            long[] dLat = next(encoded, i);
            long[] dLng = next(encoded, (int) dLat[1]);
            i = (int) dLng[1];
            lat += dLat[0];
            lng += dLng[0];
            out.add(new long[]{lat, lng});
        }
        return out;
    }

    /** Mã hoá cặp (lat, lng) đã ở đơn vị nguyên. */
    static String encode(List<long[]> points) {
        StringBuilder sb = new StringBuilder();
        long lat = 0;
        long lng = 0;
        for (long[] p : points) {
            write(sb, p[0] - lat);
            write(sb, p[1] - lng);
            lat = p[0];
            lng = p[1];
        }
        return sb.toString();
    }

    private static long[] next(String s, int index) {
        long result = 0;
        int shift = 0;
        int b;
        do {
            if (index >= s.length()) {
                throw new IllegalArgumentException("truncated polyline");
            }
            b = s.charAt(index++) - 63;
            if (b < 0 || b > 63) {
                throw new IllegalArgumentException("invalid polyline character");
            }
            result |= (long) (b & 0x1f) << shift;
            shift += 5;
        } while (b >= 0x20);
        long value = (result & 1) != 0 ? ~(result >> 1) : result >> 1;
        return new long[]{value, index};
    }

    private static void write(StringBuilder sb, long value) {
        long v = value < 0 ? ~(value << 1) : value << 1;
        while (v >= 0x20) {
            sb.append((char) ((0x20 | (v & 0x1f)) + 63));
            v >>= 5;
        }
        sb.append((char) (v + 63));
    }
}
