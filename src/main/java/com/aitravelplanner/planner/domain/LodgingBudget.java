package com.aitravelplanner.planner.domain;

import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PriceUnit;
import com.aitravelplanner.planner.domain.StayChoices.LodgingOptions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Xếp nơi ở của một phương án theo ngân sách (TASK-157 §6, AC-BE-27.6). Hàm thuần. Thứ tự ở mỗi điểm đến: có giá và vừa
 * ngân sách, giữ thứ tự {@link StayChoices#rankedLodging}; rồi có giá nhưng vượt, rẻ trước; rồi chưa có giá.
 */
public final class LodgingBudget {

    private LodgingBudget() {
    }

    /**
     * Xét theo thứ tự đi: điểm đến trước dùng nơi đã chọn, điểm đến sau tạm dùng nơi rẻ nhất có giá, để điểm đến đầu không
     * tiêu hết tiền phòng của điểm đến sau. Điểm đến không có đêm nào giữ nguyên thứ tự vì tiền phòng không đổi.
     *
     * @param ranked          mọi nơi ở của từng điểm đến, theo {@link StayChoices#rankedLodging}
     * @param dayDestinations điểm đến của từng ngày lịch; đêm của ngày cuối không tính
     * @param withinBudget    tổng chi phí phương án có trong ngân sách không khi mỗi điểm đến dùng nơi ở đã cho; điểm
     *                        đến vắng mặt ⇒ chưa biết giá phòng
     * @return tối đa {@value StayChoices#MAX_CHOICES} nơi mỗi điểm đến
     */
    public static List<LodgingOptions> choose(List<LodgingOptions> ranked, List<UUID> dayDestinations,
                                              Predicate<Map<UUID, Place>> withinBudget) {
        Set<UUID> overnight = new HashSet<>(dayDestinations.subList(0, Math.max(0, dayDestinations.size() - 1)));
        Map<UUID, Place> chosen = new HashMap<>();
        for (LodgingOptions options : ranked) {
            cheapest(options.choices()).ifPresent(p -> chosen.put(options.destinationId(), p));
        }
        List<LodgingOptions> out = new ArrayList<>();
        for (LodgingOptions options : ranked) {
            List<Place> ordered = overnight.contains(options.destinationId())
                    ? ordered(options, chosen, withinBudget) : options.choices();
            if (!ordered.isEmpty() && priced(ordered.get(0))) {
                chosen.put(options.destinationId(), ordered.get(0));
            }
            out.add(StayChoices.top(options.destinationId(), ordered));
        }
        return out;
    }

    private static List<Place> ordered(LodgingOptions options, Map<UUID, Place> chosen,
                                       Predicate<Map<UUID, Place>> withinBudget) {
        List<Place> within = new ArrayList<>();
        List<Place> over = new ArrayList<>();
        List<Place> unpriced = new ArrayList<>();
        Map<Long, Boolean> fitsByPrice = new HashMap<>(); // cùng giá thì cùng tổng
        for (Place place : options.choices()) {
            if (!priced(place)) {
                unpriced.add(place);
                continue;
            }
            boolean fits = fitsByPrice.computeIfAbsent(place.price().amountVnd(), amount -> {
                Map<UUID, Place> trial = new HashMap<>(chosen);
                trial.put(options.destinationId(), place);
                return withinBudget.test(trial);
            });
            (fits ? within : over).add(place);
        }
        over.sort(Comparator.comparing(p -> p.price().amountVnd())); // sắp ổn định: cùng giá giữ thứ tự cũ
        List<Place> out = new ArrayList<>(within);
        out.addAll(over);
        out.addAll(unpriced);
        return out;
    }

    private static Optional<Place> cheapest(List<Place> places) {
        return places.stream().filter(LodgingBudget::priced).min(Comparator.comparing(p -> p.price().amountVnd()));
    }

    private static boolean priced(Place place) {
        return place.hasPrice(PriceUnit.PER_ROOM_NIGHT);
    }
}
