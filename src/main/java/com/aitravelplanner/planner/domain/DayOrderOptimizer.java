package com.aitravelplanner.planner.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Sắp thứ tự địa điểm trong một buổi theo tổng quãng đường đường chim bay (TASK-040 FR-T040-1, FR-T040-2): hàm thuần,
 * không I/O. Quãng đường chỉ dùng để so thứ tự, không phải thời gian chặng.
 *
 * <p>Buổi có ≤ {@value #PERMUTATION_LIMIT} địa điểm ⇒ duyệt hết hoán vị theo thứ tự AI, hoà ⇒ hoán vị gặp trước; nhiều
 * hơn ⇒ láng giềng gần nhất, hoà ⇒ địa điểm AI đặt trước (Bình chốt 11/12/2026).
 */
public final class DayOrderOptimizer {

    /** Số địa điểm tối đa của một buổi để duyệt hết hoán vị (≤ 120). */
    public static final int PERMUTATION_LIMIT = 5;
    private static final double EARTH_RADIUS_METERS = 6_371_000;
    /** Chênh lệch nhỏ hơn mức này coi như bằng nhau, để phép tính số thực không phá thứ tự AI khi hoà. */
    private static final double TIE_METERS = 0.001;

    private DayOrderOptimizer() {
    }

    /** Toạ độ (độ thập phân). */
    public record Point(double lat, double lng) {
    }

    /**
     * @param points toạ độ các địa điểm của buổi theo thứ tự AI; phần tử {@code null} ⇒ địa điểm thiếu toạ độ
     * @param start  địa điểm cuối của buổi trước trong ngày; {@code null} ⇒ địa điểm đầu AI chọn giữ vị trí đầu và làm
     *               điểm xuất phát
     * @return chỉ số (theo {@code points}) theo thứ tự mới; thiếu toạ độ hoặc không có gì để sắp ⇒ thứ tự AI
     */
    public static List<Integer> order(List<Point> points, Point start) {
        Objects.requireNonNull(points, "points");
        int n = points.size();
        List<Integer> identity = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            identity.add(i);
        }
        if (points.stream().anyMatch(Objects::isNull) || (start == null && n <= 2)) {
            return identity;
        }
        List<Integer> out = new ArrayList<>(n);
        List<Integer> rest = new ArrayList<>(identity);
        Point from = start;
        if (from == null) {
            out.add(rest.remove(0));
            from = points.get(0);
        }
        out.addAll(n <= PERMUTATION_LIMIT ? bestPermutation(points, from, rest) : nearestNeighbour(points, from, rest));
        return List.copyOf(out);
    }

    /** Duyệt hoán vị theo thứ tự từ điển của chỉ số AI; chỉ đổi khi ngắn hơn hẳn ⇒ hoà giữ hoán vị gặp trước. */
    private static List<Integer> bestPermutation(List<Point> points, Point from, List<Integer> rest) {
        List<Integer> best = new ArrayList<>(rest);
        double[] bestCost = {cost(points, from, rest)};
        permute(points, from, rest, new ArrayList<>(), new boolean[rest.size()], best, bestCost);
        return best;
    }

    private static void permute(List<Point> points, Point from, List<Integer> rest, List<Integer> current,
                                boolean[] used, List<Integer> best, double[] bestCost) {
        if (current.size() == rest.size()) {
            double c = cost(points, from, current);
            if (c < bestCost[0] - TIE_METERS) {
                bestCost[0] = c;
                best.clear();
                best.addAll(current);
            }
            return;
        }
        for (int i = 0; i < rest.size(); i++) {
            if (used[i]) {
                continue;
            }
            used[i] = true;
            current.add(rest.get(i));
            permute(points, from, rest, current, used, best, bestCost);
            current.remove(current.size() - 1);
            used[i] = false;
        }
    }

    private static List<Integer> nearestNeighbour(List<Point> points, Point from, List<Integer> rest) {
        List<Integer> left = new ArrayList<>(rest);
        List<Integer> out = new ArrayList<>(rest.size());
        Point here = from;
        while (!left.isEmpty()) {
            int pick = 0;
            double nearest = meters(here, points.get(left.get(0)));
            for (int k = 1; k < left.size(); k++) {
                double d = meters(here, points.get(left.get(k)));
                if (d < nearest - TIE_METERS) {
                    nearest = d;
                    pick = k;
                }
            }
            int chosen = left.remove(pick);
            out.add(chosen);
            here = points.get(chosen);
        }
        return out;
    }

    private static double cost(List<Point> points, Point from, List<Integer> order) {
        double total = 0;
        Point here = from;
        for (int i : order) {
            total += meters(here, points.get(i));
            here = points.get(i);
        }
        return total;
    }

    /** Khoảng cách đường chim bay (haversine), mét. */
    public static double meters(Point a, Point b) {
        double lat1 = Math.toRadians(a.lat());
        double lat2 = Math.toRadians(b.lat());
        double dLat = lat2 - lat1;
        double dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.pow(Math.sin(dLng / 2), 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.sqrt(h));
    }

    /** Tổng quãng đường qua các điểm theo thứ tự; cặp có điểm thiếu toạ độ không tính. */
    public static double pathMeters(List<Point> path) {
        double total = 0;
        for (int i = 1; i < path.size(); i++) {
            Point a = path.get(i - 1);
            Point b = path.get(i);
            if (a != null && b != null) {
                total += meters(a, b);
            }
        }
        return total;
    }
}
