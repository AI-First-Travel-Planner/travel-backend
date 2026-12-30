package com.aitravelplanner.routing.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Chọn thứ tự điểm đến có tổng thời gian liên tỉnh nhỏ nhất (TASK-035, ADR-E05 sửa 09/12/2026 lần 2 S18). Hàm thuần:
 * vét cạn mọi hoán vị, không cố định điểm đầu; tổng = cộng các cặp liên tiếp theo chiều đi, không tính chặng quay về.
 * Hoán vị được liệt kê theo thứ tự từ điển của vị trí trong thứ tự nhập (thứ tự nhập đứng đầu) và chỉ thay khi tổng nhỏ
 * hơn hẳn ⇒ thứ tự khác chỉ được chọn khi ngắn hơn.
 */
public final class DestinationOrderPlanner {

    /** Một cặp có chiều. */
    public record Pair(UUID from, UUID to) {
        public Pair {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
        }
    }

    /** Một chặng của thứ tự; {@code minutes} là {@code null} khi bảng không có dòng cho cặp này. */
    public record Leg(UUID from, UUID to, Integer minutes) {
    }

    /**
     * @param suggestedOrder {@code null} khi thứ tự nhập thiếu dữ liệu
     * @param inputTotalMinutes {@code null} khi thiếu dữ liệu
     * @param suggestedTotalMinutes {@code null} khi thiếu dữ liệu
     * @param inputLegs luôn có; chặng thiếu dữ liệu có {@code minutes = null}
     * @param suggestedLegs {@code null} khi thiếu dữ liệu
     */
    public record Result(List<UUID> inputOrder, List<UUID> suggestedOrder, Integer inputTotalMinutes,
                         Integer suggestedTotalMinutes, List<Leg> inputLegs, List<Leg> suggestedLegs) {

        public boolean sufficient() {
            return suggestedOrder != null;
        }

        /** Các cặp của thứ tự nhập và thứ tự đề xuất (để lấy mốc cập nhật nguồn). */
        public List<Pair> usedPairs() {
            if (!sufficient()) {
                return List.of();
            }
            List<Pair> pairs = new ArrayList<>(pairs(inputOrder));
            for (Pair p : pairs(suggestedOrder)) {
                if (!pairs.contains(p)) {
                    pairs.add(p);
                }
            }
            return List.copyOf(pairs);
        }
    }

    private DestinationOrderPlanner() {
    }

    /**
     * @param inputOrder 2–5 điểm đến không trùng, theo thứ tự người dùng nhập
     * @param minutes thời gian theo cặp của đúng một phương tiện; cặp vắng = thiếu dữ liệu
     */
    public static Result plan(List<UUID> inputOrder, Map<Pair, Integer> minutes) {
        List<UUID> input = List.copyOf(inputOrder);
        Integer inputTotal = total(input, minutes);
        if (inputTotal == null) {
            return new Result(input, null, null, null, legs(input, minutes), null);
        }
        int n = input.size();
        int[] idx = new int[n];
        for (int i = 0; i < n; i++) {
            idx[i] = i;
        }
        List<UUID> best = input;
        int bestTotal = inputTotal;
        while (nextPermutation(idx)) {
            List<UUID> candidate = new ArrayList<>(n);
            for (int i : idx) {
                candidate.add(input.get(i));
            }
            Integer t = total(candidate, minutes);
            if (t != null && t < bestTotal) {
                best = List.copyOf(candidate);
                bestTotal = t;
            }
        }
        return new Result(input, best, inputTotal, bestTotal, legs(input, minutes), legs(best, minutes));
    }

    static List<Pair> pairs(List<UUID> order) {
        List<Pair> pairs = new ArrayList<>(order.size());
        for (int i = 1; i < order.size(); i++) {
            pairs.add(new Pair(order.get(i - 1), order.get(i)));
        }
        return pairs;
    }

    private static List<Leg> legs(List<UUID> order, Map<Pair, Integer> minutes) {
        return pairs(order).stream().map(p -> new Leg(p.from(), p.to(), minutes.get(p))).toList();
    }

    /** {@code null} khi một cặp không có dữ liệu. */
    static Integer total(List<UUID> order, Map<Pair, Integer> minutes) {
        int sum = 0;
        for (Pair p : pairs(order)) {
            Integer m = minutes.get(p);
            if (m == null) {
                return null;
            }
            sum += m;
        }
        return sum;
    }

    /** Hoán vị kế tiếp theo thứ tự từ điển; {@code false} khi đã là hoán vị cuối. */
    private static boolean nextPermutation(int[] a) {
        int i = a.length - 2;
        while (i >= 0 && a[i] >= a[i + 1]) {
            i--;
        }
        if (i < 0) {
            return false;
        }
        int j = a.length - 1;
        while (a[j] <= a[i]) {
            j--;
        }
        swap(a, i, j);
        for (int l = i + 1, r = a.length - 1; l < r; l++, r--) {
            swap(a, l, r);
        }
        return true;
    }

    private static void swap(int[] a, int i, int j) {
        int t = a[i];
        a[i] = a[j];
        a[j] = t;
    }
}
