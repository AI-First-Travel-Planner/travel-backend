package com.aitravelplanner.planner.domain;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Đo độ giống nhau giữa các phương án theo bộ địa điểm (TASK-041 FR-T041-1, BRULE-ATP-10). Hàm thuần: không tính ngày,
 * buổi hay thứ tự.
 */
public final class OptionDiversity {

    /** Hai phương án khác nhau ít hơn số địa điểm này ⇒ quá giống (Bình chốt 12/12/2026). */
    static final int MIN_DIFFERENT_PLACES = 3;

    private OptionDiversity() {
    }

    /** Số cặp phương án có ít hơn {@value #MIN_DIFFERENT_PLACES} địa điểm chỉ nằm ở một trong hai. */
    public static int similarPairs(List<Set<UUID>> options) {
        int pairs = 0;
        for (int i = 0; i < options.size(); i++) {
            for (int j = i + 1; j < options.size(); j++) {
                if (different(options.get(i), options.get(j)) < MIN_DIFFERENT_PLACES) {
                    pairs++;
                }
            }
        }
        return pairs;
    }

    /**
     * Thêm {@code placeId} vào {@code own} làm hai phương án giống nhau hơn và còn khác nhau dưới
     * {@value #MIN_DIFFERENT_PLACES} địa điểm (TASK-042 FR-T042-5).
     */
    static boolean wouldBeTooSimilar(Set<UUID> own, Set<UUID> other, UUID placeId) {
        return !own.contains(placeId) && other.contains(placeId)
                && different(own, other) - 1 < MIN_DIFFERENT_PLACES;
    }

    private static long different(Set<UUID> a, Set<UUID> b) {
        long common = a.stream().filter(b::contains).count();
        return a.size() + b.size() - 2 * common;
    }

    /**
     * Đủ địa điểm để làm phương án khác nhau: với từng điểm đến, số địa điểm dùng được ≥ 2 × số ngày có khung giờ + 2
     * (FR-T041-2, cùng điều kiện với quy tắc 13 của prompt).
     *
     * @param daysByDestination   số ngày có khung giờ của từng điểm đến
     * @param placesByDestination số địa điểm dùng được; thiếu điểm đến ⇒ 0
     */
    public static boolean enoughPlaces(Map<UUID, Integer> daysByDestination, Map<UUID, Integer> placesByDestination) {
        return daysByDestination.entrySet().stream()
                .allMatch(e -> placesByDestination.getOrDefault(e.getKey(), 0) >= 2 * e.getValue() + 2);
    }
}
