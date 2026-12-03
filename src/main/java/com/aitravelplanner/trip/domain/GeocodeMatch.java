package com.aitravelplanner.trip.domain;

import com.aitravelplanner.common.text.TextFold;
import com.aitravelplanner.itinerary.domain.GeoDistance;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Tìm lại đúng điểm đến trong kết quả geocoding — hàm thuần (journal 2026-11-04-no-mock-criteria-planner AC 8).
 * Cùng tên (bỏ dấu, khớp đúng) và cách toạ độ đang lưu ≤ {@code maxMeters}; nhiều kết quả ⇒ gần nhất.
 */
public final class GeocodeMatch {

    private GeocodeMatch() {
    }

    public record Candidate(String ref, String name, BigDecimal latitude, BigDecimal longitude) {
    }

    public static Optional<Candidate> pickSame(String name, BigDecimal latitude, BigDecimal longitude,
                                               List<Candidate> results, double maxMeters) {
        String folded = TextFold.fold(name);
        return results.stream()
                .filter(r -> r.latitude() != null && r.longitude() != null)
                .filter(r -> TextFold.fold(r.name()).equals(folded))
                .filter(r -> distance(latitude, longitude, r) <= maxMeters)
                .min(Comparator.comparingDouble(r -> distance(latitude, longitude, r)));
    }

    private static double distance(BigDecimal lat, BigDecimal lng, Candidate r) {
        return GeoDistance.meters(lat.doubleValue(), lng.doubleValue(), r.latitude().doubleValue(),
                r.longitude().doubleValue());
    }
}
