package com.aitravelplanner.costing.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.costing.domain.CostCalculator.CostInput;
import com.aitravelplanner.costing.domain.CostCalculator.LodgingStay;
import com.aitravelplanner.costing.domain.CostCalculator.Price;
import com.aitravelplanner.costing.domain.CostEstimate.Source;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Dựng đầu vào {@code CostCalculator} từ danh sách ngày của một phương án hoặc lịch trình đã lưu — dùng chung cho
 * pipeline (TASK-011) và lịch trình khi đọc (TASK-016 §6) để hai nơi luôn cùng cách tính. Hàm thuần. Chưa có lựa chọn
 * lưu trú/ăn uống (FR-BE-27, 28) và giá chặng (FR-BE-29) ⇒ các khoản đó là {@code null} — không bịa giá.
 */
public final class PlanCostInputs {

    private static final Price UNKNOWN = new Price(null, null);

    private PlanCostInputs() {
    }

    /** Một ngày lịch: điểm đến của ngày + giá vé/người của từng hoạt động theo thứ tự giờ. */
    public record DayCost(UUID destinationId, List<Price> tickets) {

        public DayCost {
            Objects.requireNonNull(destinationId, "destinationId");
            tickets = List.copyOf(tickets);
        }
    }

    /**
     * @param travelerCount {@code null} ⇒ tạm tính 1 người (CostCalculator)
     * @param modes         phương tiện hiệu lực — quyết nhóm gửi xe
     */
    public static CostInput of(List<DayCost> days, Integer travelerCount, long budgetVnd, Set<TransportMode> modes) {
        List<LodgingStay> lodging = new ArrayList<>();
        int run = 0;
        for (int i = 0; i < days.size(); i++) {
            run++;
            UUID destination = days.get(i).destinationId();
            boolean last = i == days.size() - 1;
            if (last || !days.get(i + 1).destinationId().equals(destination)) {
                lodging.add(new LodgingStay(destination, run, UNKNOWN));
                run = 0;
            }
        }
        List<Price> dining = days.stream().map(d -> UNKNOWN).toList();
        List<Price> tickets = new ArrayList<>();
        List<Price> legs = new ArrayList<>();
        for (DayCost day : days) {
            tickets.addAll(day.tickets());
            for (int k = 1; k < day.tickets().size(); k++) {
                legs.add(UNKNOWN);
            }
        }
        return new CostInput(days.size(), travelerCount, budgetVnd, lodging, dining, tickets, legs, modes);
    }

    /** Giá vé/người của địa điểm tham quan; thiếu giá ⇒ {@code Price(null)} kèm nguồn. */
    public static Price ticketPrice(Place place) {
        Place.PlacePrice price = place.price();
        Long amount = price != null && price.status() == DataStatus.KNOWN ? price.amountVnd() : null;
        String name = price != null && price.source() != null ? price.source() : place.source();
        Instant updatedAt = price != null && price.updatedAt() != null ? price.updatedAt() : place.updatedAt();
        return new Price(amount, new Source(name, updatedAt));
    }
}
