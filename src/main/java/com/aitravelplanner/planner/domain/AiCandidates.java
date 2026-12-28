package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Chọn điểm tham quan gửi AI khi điểm đến có nhiều nơi hơn giới hạn (TASK-158 §6). Hàm thuần: cùng đầu vào thì cùng kết
 * quả. Code vẫn dùng đủ dữ liệu của điểm đến cho các bước sau AI.
 */
public final class AiCandidates {

    static final int MIN_PER_DESTINATION = 60;
    static final int PER_DAY = 12;
    /** Nhãn nguồn của thời lượng, giá đặt sẵn theo loại nơi ({@code place-api.md} §3.3, §3.4). */
    static final String ESTIMATED_BY_TYPE = "ước tính theo loại địa điểm";

    private AiCandidates() {
    }

    /**
     * @param attractions     điểm tham quan của các điểm đến trong chuyến đi
     * @param dayDestinations điểm đến của từng ngày
     * @return id các nơi được gửi; điểm đến không vượt giới hạn thì đủ mọi nơi
     */
    public static Set<UUID> select(Collection<Place> attractions, List<UUID> dayDestinations,
                                   List<Interest> interests) {
        Map<UUID, Long> days = dayDestinations.stream()
                .collect(Collectors.groupingBy(d -> d, Collectors.counting()));
        Comparator<Place> order = order(Set.copyOf(interests));
        Set<UUID> out = new HashSet<>();
        attractions.stream().collect(Collectors.groupingBy(Place::destinationId)).forEach((destination, places) ->
                places.stream().sorted(order)
                        .limit(Math.max(MIN_PER_DESTINATION, PER_DAY * days.getOrDefault(destination, 0L)))
                        .forEach(p -> out.add(p.id())));
        return out;
    }

    /**
     * Nơi đã biết thời lượng, rồi nơi có thời lượng do đội dự án nhập, rồi thứ tự FR-BE-26. Điểm nổi tiếng thường được
     * nhập tay nhưng chưa có điểm sao, nên không xét sao trước.
     */
    private static Comparator<Place> order(Set<Interest> wanted) {
        return Comparator.comparing((Place p) -> !hasDuration(p))
                .thenComparing(p -> hasDuration(p) && ESTIMATED_BY_TYPE.equals(p.visitDuration().source()))
                .thenComparing(p -> -matches(p, wanted))
                .thenComparing(Place::rating, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Place::ratingCount, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Place::id);
    }

    private static boolean hasDuration(Place place) {
        return place.visitDuration() != null && place.visitDuration().status() == DataStatus.KNOWN;
    }

    private static long matches(Place place, Set<Interest> wanted) {
        return place.interestTags() == null ? 0
                : place.interestTags().stream().distinct().filter(wanted::contains).count();
    }
}
