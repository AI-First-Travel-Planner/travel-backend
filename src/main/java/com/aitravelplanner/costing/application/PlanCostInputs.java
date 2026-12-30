package com.aitravelplanner.costing.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.costing.domain.CostCalculator.CostInput;
import com.aitravelplanner.costing.domain.CostCalculator.DayDining;
import com.aitravelplanner.costing.domain.CostCalculator.LodgingStay;
import com.aitravelplanner.costing.domain.CostCalculator.Price;
import com.aitravelplanner.costing.domain.CostEstimate.Source;
import com.aitravelplanner.costing.domain.MealSlots;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Dựng đầu vào {@code CostCalculator} từ danh sách ngày của một phương án hoặc lịch trình đã lưu — dùng chung cho
 * pipeline (TASK-011) và lịch trình khi đọc (TASK-016 §6) để hai nơi luôn cùng cách tính. Hàm thuần. Lưu trú, ăn uống
 * lấy giá lựa chọn hạng 1 (TASK-028); chưa có giá chặng (FR-BE-29) ⇒ {@code null} — không bịa giá.
 */
public final class PlanCostInputs {

    private static final Price UNKNOWN = new Price(null, null);

    private PlanCostInputs() {
    }

    /**
     * Một ngày lịch: điểm đến của ngày và tiền của từng hoạt động. Mỗi hoạt động nằm ở đúng một danh sách.
     *
     * @param tickets giá vé/người của hoạt động không có ngân sách riêng
     * @param budgets ngân sách riêng, tiền cả nhóm (TASK-192)
     */
    public record DayCost(UUID destinationId, List<Price> tickets, List<Long> budgets) {

        public DayCost {
            Objects.requireNonNull(destinationId, "destinationId");
            tickets = List.copyOf(tickets);
            budgets = List.copyOf(budgets);
        }

        public DayCost(UUID destinationId, List<Price> tickets) {
            this(destinationId, tickets, List.of());
        }

        public static DayCost of(UUID destinationId, List<ActivityCost> activities) {
            return new DayCost(destinationId,
                    activities.stream().filter(a -> a.budgetVnd() == null).map(ActivityCost::ticket).toList(),
                    activities.stream().map(ActivityCost::budgetVnd).filter(Objects::nonNull).toList());
        }
    }

    /** @param budgetVnd ngân sách riêng, {@code null} ⇒ dùng giá vé */
    public record ActivityCost(Price ticket, Long budgetVnd) {
    }

    /**
     * @param travelerCount {@code null} ⇒ tạm tính 1 người (CostCalculator)
     * @param modes         phương tiện hiệu lực — quyết nhóm gửi xe
     */
    public static CostInput of(List<DayCost> days, Integer travelerCount, long budgetVnd, Set<TransportMode> modes) {
        return of(days, Map.of(), days.stream().map(d -> DayDining.same(UNKNOWN)).toList(), travelerCount, budgetVnd,
                modes);
    }

    /**
     * @param lodgingByDestination giá phòng/đêm của nơi ở hạng 1 theo điểm đến; thiếu điểm đến ⇒ {@code Price(null)}
     * @param diningByDay          ăn uống từng ngày, dựng bằng {@link #dining}; cùng số phần tử với {@code days}
     */
    public static CostInput of(List<DayCost> days, Map<UUID, Price> lodgingByDestination, List<DayDining> diningByDay,
                               Integer travelerCount, long budgetVnd, Set<TransportMode> modes) {
        if (diningByDay.size() != days.size()) {
            throw new IllegalArgumentException("one dining price per day");
        }
        List<LodgingStay> lodging = new ArrayList<>();
        int run = 0;
        for (int i = 0; i < days.size(); i++) {
            run++;
            UUID destination = days.get(i).destinationId();
            boolean last = i == days.size() - 1;
            if (last || !days.get(i + 1).destinationId().equals(destination)) {
                lodging.add(new LodgingStay(destination, run, lodgingByDestination.getOrDefault(destination, UNKNOWN)));
                run = 0;
            }
        }
        List<Price> tickets = new ArrayList<>();
        List<Long> budgets = new ArrayList<>();
        List<Price> legs = new ArrayList<>();
        for (DayCost day : days) {
            tickets.addAll(day.tickets());
            budgets.addAll(day.budgets());
            for (int k = 1; k < day.tickets().size() + day.budgets().size(); k++) {
                legs.add(UNKNOWN);
            }
        }
        return new CostInput(days.size(), travelerCount, budgetVnd, lodging, diningByDay, tickets, budgets, legs,
                modes);
    }

    /** Giá phòng/đêm của nơi ở hạng 1; không có lựa chọn, chưa biết giá hoặc sai đơn vị ⇒ {@code Price(null)}. */
    public static Price lodgingPrice(Place place) {
        return place == null ? UNKNOWN : priceOf(place, Place.PriceUnit.PER_ROOM_NIGHT);
    }

    /**
     * Ăn uống của một ngày (TASK-080 §6) — một công thức cho phương án, lịch trình, xem trước của La Cà.
     *
     * @param lunch  quán trưa đang chọn; {@code null} ⇒ có bữa mà không có quán (thiếu giá)
     * @param dinner quán tối đang chọn, như {@code lunch}
     */
    public static DayDining dining(MealSlots slots, Place lunch, Place dinner) {
        return new DayDining(slots.lunch() ? diningPrice(lunch) : null, slots.dinner() ? diningPrice(dinner) : null,
                slots.breakfast());
    }

    /** Giá/người của một quán; không có quán, chưa biết giá hoặc sai đơn vị ⇒ {@code Price(null)}. */
    public static Price diningPrice(Place place) {
        return place == null ? UNKNOWN : priceOf(place, Place.PriceUnit.PER_PERSON);
    }

    /** Giá vé/người của địa điểm tham quan; thiếu giá ⇒ {@code Price(null)} kèm nguồn. */
    public static Price ticketPrice(Place place) {
        return priceOf(place, null);
    }

    /** {@code unit = null} ⇒ không kiểm đơn vị (vé, như TASK-016). Sai đơn vị ⇒ không đổi đơn vị, coi như thiếu. */
    private static Price priceOf(Place place, Place.PriceUnit unit) {
        Place.PlacePrice price = place.price();
        boolean usable = price != null && price.status() == DataStatus.KNOWN
                && (unit == null || price.unit() == unit);
        Long amount = usable ? price.amountVnd() : null;
        String name = price != null && price.source() != null ? price.source() : place.source();
        Instant updatedAt = price != null && price.updatedAt() != null ? price.updatedAt() : place.updatedAt();
        return new Price(amount, new Source(name, updatedAt));
    }
}
