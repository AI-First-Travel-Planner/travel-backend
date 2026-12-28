package com.aitravelplanner.planner.domain;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Đo việc dùng lại địa điểm giữa các phương án và mức đủ địa điểm theo ba nhịp đi (TASK-139, BRULE-ATP-10). Hàm thuần:
 * không tính ngày, buổi hay thứ tự.
 */
public final class OptionDiversity {

    /**
     * Số nơi mục tiêu của một ngày.
     *
     * @param places theo thứ tự {@link OptionPace}, đã trừ nơi giữ lại (FR-T139-1)
     */
    public record DayTarget(UUID destinationId, List<Integer> places) {

        public DayTarget {
            places = List.copyOf(places);
        }
    }

    private OptionDiversity() {
    }

    /** Số cặp phương án dùng lại quá nửa (FR-T139-3). */
    public static int reusingPairs(List<Set<UUID>> options) {
        int pairs = 0;
        for (int i = 0; i < options.size(); i++) {
            for (int j = i + 1; j < options.size(); j++) {
                if (reusesMoreThanHalf(common(options.get(i), options.get(j)), options.get(i).size(),
                        options.get(j).size())) {
                    pairs++;
                }
            }
        }
        return pairs;
    }

    /** Thêm {@code placeId}, địa điểm phương án kia đang có, làm cặp dùng lại quá nửa (FR-T139-6). */
    static boolean wouldReuseMoreThanHalf(Set<UUID> own, Set<UUID> other, UUID placeId) {
        return !own.contains(placeId) && other.contains(placeId)
                && reusesMoreThanHalf(common(own, other) + 1, own.size() + 1, other.size());
    }

    /** Số địa điểm chung lớn hơn một nửa số địa điểm của phương án ít địa điểm hơn. */
    private static boolean reusesMoreThanHalf(long common, int a, int b) {
        return 2 * common > Math.min(a, b);
    }

    private static long common(Set<UUID> a, Set<UUID> b) {
        return a.stream().filter(b::contains).count();
    }

    /**
     * Đủ địa điểm để làm khác (TASK-139 §6.2): từng điểm đến có ≥ T(packed) + ⌈T(balanced) / 2⌉ địa điểm dùng được.
     *
     * @param usable số địa điểm dùng được theo điểm đến; thiếu điểm đến ⇒ 0
     */
    public static boolean enoughPlaces(List<DayTarget> days, Map<UUID, Integer> usable) {
        Map<UUID, Integer> packed = byDestination(days, OptionPace.PACKED);
        Map<UUID, Integer> balanced = byDestination(days, OptionPace.BALANCED);
        return packed.entrySet().stream().allMatch(e -> usable.getOrDefault(e.getKey(), 0)
                >= e.getValue() + (balanced.get(e.getKey()) + 1) / 2);
    }

    /**
     * Số nhịp có thể đạt với dữ liệu (§6.3). Mục tiêu đã trừ nơi giữ lại nên nơi giữ lại có ở cả hai vế, không cần cộng.
     */
    public static int reachablePaces(List<DayTarget> days, Map<UUID, Integer> usable) {
        int reachable = 1; // relaxed không có mức tối thiểu
        for (OptionPace pace : List.of(OptionPace.PACKED, OptionPace.BALANCED)) {
            int most = total(days, pace);
            int sparser = total(days, OptionPace.values()[pace.ordinal() + 1]);
            int possible = byDestination(days, pace).entrySet().stream()
                    .mapToInt(e -> Math.min(e.getValue(), usable.getOrDefault(e.getKey(), 0))).sum();
            if (most > sparser && possible >= minimumPlaces(most, sparser)) {
                reachable++;
            }
        }
        return reachable;
    }

    /** Mức tối thiểu của một nhịp: trung bình trần của nó và của nhịp thưa hơn, làm tròn lên (TASK-138 §6.3). */
    public static int minimumPlaces(int most, int sparser) {
        return (most + sparser + 1) / 2;
    }

    public static int total(List<DayTarget> days, OptionPace pace) {
        return days.stream().mapToInt(d -> d.places().get(pace.ordinal())).sum();
    }

    private static Map<UUID, Integer> byDestination(List<DayTarget> days, OptionPace pace) {
        Map<UUID, Integer> out = new HashMap<>();
        days.forEach(d -> out.merge(d.destinationId(), d.places().get(pace.ordinal()), Integer::sum));
        return out;
    }
}
