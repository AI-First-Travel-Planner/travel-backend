package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.Place.PriceUnit;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Lựa chọn lưu trú theo điểm đến và ăn uống theo ngày, do code chọn, không hỏi AI (TASK-028 §6, OQ-BE-10). Hàm thuần.
 * Thứ tự: nơi có giá phòng/đêm trước (TASK-141), rồi số sở thích của chuyến khớp với thẻ của địa điểm giảm dần, rồi
 * đánh giá giảm dần (thiếu xếp sau), rồi {@code place.id} tăng dần. Ăn uống theo {@link DiningChoices} (TASK-043).
 * Pipeline xét ngân sách ({@link LodgingBudget}, TASK-157) và tính ăn uống riêng cho từng phương án.
 */
public final class StayChoices {

    static final int MAX_CHOICES = 3;

    private StayChoices() {
    }

    /** {@code choices} theo hạng 1..n; rỗng khi điểm đến không có nơi ở. Trong {@link Result} thì tối đa 3. */
    public record LodgingOptions(UUID destinationId, List<Place> choices) {

        public LodgingOptions {
            Objects.requireNonNull(destinationId, "destinationId");
            choices = List.copyOf(choices);
        }
    }

    /**
     * @param lodging     theo thứ tự điểm đến của chuyến
     * @param diningByDay theo thứ tự ngày lịch, mỗi ngày trưa, tối, cà phê (TASK-080)
     */
    public record Result(List<LodgingOptions> lodging, List<List<DiningChoices.Choice>> diningByDay) {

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
        List<LodgingOptions> lodging = new ArrayList<>();
        for (LodgingOptions all : rankedLodging(destinationIds, places, interests)) {
            lodging.add(top(all.destinationId(), all.choices()));
        }

        // Chưa biết lịch của phương án: không xét giờ mở cửa, khoảng cách
        List<DiningChoices.Day> days = dayDestinations.stream()
                .map(d -> DiningChoices.Day.of(d, null, List.of())).toList();
        return new Result(lodging, DiningChoices.of(days, places, interests));
    }

    /** Mọi nơi ở của từng điểm đến theo thứ tự ở đầu lớp, chưa cắt còn 3 và chưa xét ngân sách. */
    public static List<LodgingOptions> rankedLodging(List<UUID> destinationIds, Collection<Place> places,
                                                     List<Interest> interests) {
        Set<Interest> wanted = Set.copyOf(interests);
        return destinationIds.stream().map(d -> new LodgingOptions(d, ranked(places, d, wanted))).toList();
    }

    static LodgingOptions top(UUID destination, List<Place> ranked) {
        return new LodgingOptions(destination, ranked.subList(0, Math.min(MAX_CHOICES, ranked.size())));
    }

    private static List<Place> ranked(Collection<Place> places, UUID destination, Set<Interest> wanted) {
        return places.stream()
                .filter(p -> p.type() == PlaceType.LODGING && destination.equals(p.destinationId()))
                .sorted(Comparator.<Place, Boolean>comparing(p -> !p.hasPrice(PriceUnit.PER_ROOM_NIGHT))
                        .thenComparingInt(p -> -matches(p, wanted))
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
