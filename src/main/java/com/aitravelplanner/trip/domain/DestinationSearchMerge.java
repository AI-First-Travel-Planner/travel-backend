package com.aitravelplanner.trip.domain;

import com.aitravelplanner.common.text.TextFold;
import com.aitravelplanner.itinerary.domain.GeoDistance;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Gộp kết quả tìm điểm đến — hàm thuần. Điểm đến đã lưu khớp tên đứng trước (khớp đầu tên trước, rồi tên ngắn hơn);
 * kết quả của nhà cung cấp trùng điểm đến đã lưu (cùng {@code providerRef}, hoặc cùng tên và cách ≤ 20 km)
 * hiện như điểm đến đã lưu, không hiện hai lần.
 */
public final class DestinationSearchMerge {

    static final double SAME_PLACE_METERS = 20_000;

    private DestinationSearchMerge() {
    }

    /** Điểm đến đã lưu. {@code sourceRef = null}: không đến từ nhà cung cấp (dữ liệu mẫu). */
    public record Known(UUID id, String name, String region, BigDecimal latitude, BigDecimal longitude,
                        String sourceRef) {
    }

    /** Một kết quả geocoding của nhà cung cấp (chưa lưu). */
    public record Remote(String ref, String name, String fullName, String region, BigDecimal latitude,
                         BigDecimal longitude) {
    }

    /** {@code destinationId != null}: đã lưu (dùng được ngay cho chuyến đi). Ngược lại cần lưu qua {@code providerRef}. */
    public record Item(UUID destinationId, String providerRef, String name, String fullName, String region,
                       BigDecimal latitude, BigDecimal longitude) {
    }

    public static List<Item> merge(String query, List<Known> known, List<Remote> remote, int limit) {
        String q = TextFold.fold(query);
        List<Item> out = new ArrayList<>();
        Set<UUID> listed = new LinkedHashSet<>();

        known.stream()
                .filter(k -> TextFold.contains(k.name(), query))
                .sorted(Comparator.comparing((Known k) -> !TextFold.fold(k.name()).startsWith(q))
                        .thenComparingInt(k -> TextFold.fold(k.name()).length())
                        .thenComparing(k -> TextFold.fold(k.name())))
                .forEach(k -> {
                    out.add(local(k));
                    listed.add(k.id());
                });

        for (Remote r : remote) {
            Known same = sameAs(r, known);
            if (same == null) {
                out.add(new Item(null, r.ref(), r.name(), r.fullName(), r.region(), r.latitude(), r.longitude()));
            } else if (listed.add(same.id())) {
                out.add(local(same));
            }
        }
        return out.size() > limit ? List.copyOf(out.subList(0, limit)) : List.copyOf(out);
    }

    private static Known sameAs(Remote r, List<Known> known) {
        for (Known k : known) {
            if (k.sourceRef() != null && Objects.equals(k.sourceRef(), r.ref())) {
                return k;
            }
        }
        String name = TextFold.fold(r.name());
        for (Known k : known) {
            if (TextFold.fold(k.name()).equals(name) && within(k, r)) {
                return k;
            }
        }
        return null;
    }

    private static boolean within(Known k, Remote r) {
        if (k.latitude() == null || k.longitude() == null || r.latitude() == null || r.longitude() == null) {
            return false;
        }
        return GeoDistance.meters(k.latitude().doubleValue(), k.longitude().doubleValue(),
                r.latitude().doubleValue(), r.longitude().doubleValue()) <= SAME_PLACE_METERS;
    }

    private static Item local(Known k) {
        return new Item(k.id(), null, k.name(), null, k.region(), k.latitude(), k.longitude());
    }
}
