package com.aitravelplanner.trip.api.dto;

import com.aitravelplanner.trip.domain.BudgetFit;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Gợi ý điểm đến, xếp sẵn: hợp ngân sách → khớp sở thích → gần hơn. */
public record DestinationSuggestionResponse(Criteria criteria, List<Item> suggestions) {

    /** Tiêu chí đã áp (sau mặc định). Không trả lại toạ độ — chỉ báo có/không. */
    public record Criteria(boolean hasLocation, Long budget, int days, int people, List<String> interests,
                           Double maxDistanceKm) {
    }

    /**
     * @param distanceKm     đường chim bay; {@code null} khi không gửi vị trí
     * @param budgetFit      {@code null} khi không gửi ngân sách
     * @param estimatedCost  {@code avgDailyCostPerPerson × days × people}, chưa gồm đi lại tới điểm đến; {@code null}
     *                       = chưa biết
     * @param overBudgetBy   chỉ khi {@code budgetFit = OVER}
     */
    public record Item(UUID destinationId, String name, String region, BigDecimal latitude, BigDecimal longitude,
                       Double distanceKm, BudgetFit budgetFit, Long estimatedCost, Long overBudgetBy,
                       Long avgDailyCostPerPerson, String costSource, List<String> matchedInterests, long placeCount,
                       ImageResponse image) {
    }
}
