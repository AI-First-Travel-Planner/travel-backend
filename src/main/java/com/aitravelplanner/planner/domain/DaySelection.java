package com.aitravelplanner.planner.domain;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Địa điểm đã chọn cho một ngày, đúng thứ tự (TASK-009). TASK-011 dựng từ kết quả chọn của AI và dữ liệu chặng.
 *
 * @param legMinutesBefore thời gian chặng đã biết (phút) từ hoạt động trước tới địa điểm, theo id địa điểm;
 *                         không có khoá ⇒ chặng chưa xác định, bộ xếp giờ dùng khoảng đệm (OQ-BE-03)
 * @param intercityLeg     chặng liên tỉnh đầu ngày, {@code null} nếu không có
 */
public record DaySelection(UUID destinationId, List<SchedulablePlace> places, Map<UUID, Integer> legMinutesBefore,
                           IntercityLeg intercityLeg) {

    public DaySelection {
        Objects.requireNonNull(destinationId, "destinationId");
        places = List.copyOf(Objects.requireNonNull(places, "places"));
        legMinutesBefore = Map.copyOf(legMinutesBefore == null ? Map.of() : legMinutesBefore);
        legMinutesBefore.values().forEach(m -> {
            if (m < 0) {
                throw new IllegalArgumentException("leg minutes must be >= 0");
            }
        });
    }

    /**
     * Chặng liên tỉnh ({@code itinerary-api.md} §3.6 {@code scope = intercity}).
     *
     * @param durationMinutes {@code null} ⇒ chưa xác định
     */
    public record IntercityLeg(UUID fromDestinationId, UUID toDestinationId, Integer durationMinutes) {

        public IntercityLeg {
            Objects.requireNonNull(fromDestinationId, "fromDestinationId");
            Objects.requireNonNull(toDestinationId, "toDestinationId");
            if (durationMinutes != null && durationMinutes < 0) {
                throw new IllegalArgumentException("durationMinutes must be >= 0 or null");
            }
        }
    }
}
