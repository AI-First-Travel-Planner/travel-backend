package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Thứ tự ưu tiên địa điểm trong danh mục khi địa điểm dự phòng AI đề xuất không đủ lấp ngày (TASK-105 FR-T105-2). Hàm
 * thuần: chỉ xếp thứ tự, {@link GapFiller} và {@link RepeatedPlaces} quyết có dùng không.
 */
public final class CatalogPlaces {

    private CatalogPlaces() {
    }

    /**
     * Địa điểm có ít nhất một sở thích của chuyến đi đứng trước, rồi tới địa điểm gần các hoạt động trong ngày hơn;
     * thiếu toạ độ đứng sau. Bằng nhau ⇒ theo id, để cùng đầu vào cho cùng kết quả (AC-BE-22.7).
     *
     * @param usable điểm tham quan dùng được cho ngày này: đúng điểm đến, không trùng hoạt động giữ lại
     * @param all    tra toạ độ của hoạt động trong ngày
     */
    public static List<Place> ordered(Day day, Collection<Place> usable, Map<UUID, Place> all,
                                      List<Interest> interests) {
        Set<Interest> wanted = Set.copyOf(interests);
        List<DayOrderOptimizer.Point> anchors = day.activities().stream().map(a -> point(all.get(a.place().id())))
                .filter(Objects::nonNull).toList();
        return usable.stream()
                .sorted(Comparator.comparing((Place p) -> !matches(p, wanted))
                        .thenComparingDouble(p -> meters(p, anchors))
                        .thenComparing(Place::id))
                .toList();
    }

    private static boolean matches(Place place, Set<Interest> wanted) {
        return place.interestTags() != null && place.interestTags().stream().anyMatch(wanted::contains);
    }

    private static double meters(Place place, List<DayOrderOptimizer.Point> anchors) {
        DayOrderOptimizer.Point at = point(place);
        return at == null ? Double.MAX_VALUE
                : anchors.stream().mapToDouble(a -> DayOrderOptimizer.meters(at, a)).min().orElse(Double.MAX_VALUE);
    }

    private static DayOrderOptimizer.Point point(Place place) {
        return place == null || place.coordinates() == null ? null
                : new DayOrderOptimizer.Point(place.coordinates().lat().doubleValue(),
                place.coordinates().lng().doubleValue());
    }
}
