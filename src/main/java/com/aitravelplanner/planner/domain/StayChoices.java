package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Lựa chọn lưu trú theo điểm đến và ăn uống theo ngày, do code chọn, không hỏi AI (TASK-028 §6, OQ-BE-10). Hàm thuần.
 * Thứ tự: số sở thích của chuyến khớp với thẻ của địa điểm giảm dần, rồi đánh giá giảm dần (thiếu xếp sau), rồi
 * {@code place.id} tăng dần. Ăn uống: ngày sau của cùng điểm đến ưu tiên quán phù hợp chưa gợi ý ở ngày trước.
 */
public final class StayChoices {

    static final int MAX_CHOICES = 3;

    private StayChoices() {
    }

    /** {@code choices} theo hạng 1..n, tối đa 3; rỗng khi điểm đến không có nơi ở. */
    public record LodgingOptions(UUID destinationId, List<Place> choices) {

        public LodgingOptions {
            Objects.requireNonNull(destinationId, "destinationId");
            choices = List.copyOf(choices);
        }
    }

    /**
     * @param lodging     theo thứ tự điểm đến của chuyến
     * @param diningByDay theo thứ tự ngày lịch, mỗi ngày theo hạng 1..n, tối đa 3
     */
    public record Result(List<LodgingOptions> lodging, List<List<Place>> diningByDay) {

        public Result {
            lodging = List.copyOf(lodging);
            diningByDay = diningByDay.stream().map(List::copyOf).toList();
        }

        public static Result empty(int days) {
            return new Result(List.of(), java.util.Collections.nCopies(days, List.of()));
        }
    }

    /**
     * @param destinationIds  điểm đến của chuyến, theo thứ tự
     * @param dayDestinations điểm đến của từng ngày lịch
     * @param places          địa điểm của các điểm đến (mọi loại; chỉ lấy {@code lodging}, {@code dining})
     * @param interests       sở thích hiệu lực của chuyến
     */
    public static Result of(List<UUID> destinationIds, List<UUID> dayDestinations, Collection<Place> places,
                            List<Interest> interests) {
        Set<Interest> wanted = Set.copyOf(interests);
        List<LodgingOptions> lodging = new ArrayList<>();
        for (UUID destination : destinationIds) {
            List<Place> ranked = ranked(places, destination, PlaceType.LODGING, wanted);
            lodging.add(new LodgingOptions(destination, ranked.subList(0, Math.min(MAX_CHOICES, ranked.size()))));
        }

        Map<UUID, List<Place>> diningRanked = new HashMap<>();
        Map<UUID, Set<UUID>> shown = new HashMap<>();
        List<List<Place>> diningByDay = new ArrayList<>();
        for (UUID destination : dayDestinations) {
            List<Place> ranked = diningRanked.computeIfAbsent(destination,
                    d -> ranked(places, d, PlaceType.DINING, wanted));
            Set<UUID> before = shown.computeIfAbsent(destination, d -> new HashSet<>());
            List<Place> day = pickDay(ranked, before, wanted);
            day.forEach(p -> before.add(p.id()));
            diningByDay.add(day);
        }
        return new Result(lodging, diningByDay);
    }

    /** Nhóm 1 phù hợp chưa gợi ý · nhóm 2 phù hợp đã gợi ý · nhóm 3 còn lại; mỗi nhóm giữ thứ hạng (TASK-028 §6). */
    private static List<Place> pickDay(List<Place> ranked, Set<UUID> shownBefore, Set<Interest> wanted) {
        boolean anyMatch = ranked.stream().anyMatch(p -> matches(p, wanted) > 0);
        LinkedHashSet<Place> out = new LinkedHashSet<>();
        List<Place> suitable = ranked.stream().filter(p -> !anyMatch || matches(p, wanted) > 0).toList();
        suitable.stream().filter(p -> !shownBefore.contains(p.id())).forEach(out::add);
        suitable.stream().filter(p -> shownBefore.contains(p.id())).forEach(out::add);
        out.addAll(ranked);
        return out.stream().limit(MAX_CHOICES).toList();
    }

    private static List<Place> ranked(Collection<Place> places, UUID destination, PlaceType type,
                                      Set<Interest> wanted) {
        return places.stream()
                .filter(p -> p.type() == type && destination.equals(p.destinationId()))
                .sorted(Comparator.<Place>comparingInt(p -> -matches(p, wanted))
                        .thenComparing(Place::rating, Comparator.nullsLast(Comparator.<BigDecimal>reverseOrder()))
                        .thenComparing(Place::id))
                .toList();
    }

    private static int matches(Place place, Set<Interest> wanted) {
        if (place.interestTags() == null) {
            return 0;
        }
        return (int) place.interestTags().stream().distinct().filter(wanted::contains).count();
    }
}
