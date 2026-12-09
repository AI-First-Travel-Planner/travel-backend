package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.TransportMode;

import java.time.Instant;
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
     * Chặng liên tỉnh ({@code itinerary-api.md} v0.6 §3.6 {@code scope = intercity}, TASK-036).
     *
     * @param transportMode   phương tiện liên tỉnh của chuyến đi, {@code null} khi chưa chọn
     * @param durationMinutes {@code null} ⇒ chưa xác định
     * @param distanceMeters  {@code null} ⇒ chưa xác định
     * @param sourceName      nguồn của dòng bảng chặng liên tỉnh, {@code null} khi không có dòng
     * @param sourceUpdatedAt thời điểm cập nhật của dòng, {@code null} khi không có dòng
     */
    public record IntercityLeg(UUID fromDestinationId, UUID toDestinationId, TransportMode transportMode,
                               Integer durationMinutes, Integer distanceMeters, String sourceName,
                               Instant sourceUpdatedAt) {

        public IntercityLeg {
            Objects.requireNonNull(fromDestinationId, "fromDestinationId");
            Objects.requireNonNull(toDestinationId, "toDestinationId");
            if (durationMinutes != null && durationMinutes < 0) {
                throw new IllegalArgumentException("durationMinutes must be >= 0 or null");
            }
            if (distanceMeters != null && distanceMeters < 0) {
                throw new IllegalArgumentException("distanceMeters must be >= 0 or null");
            }
        }

        /** Chưa có phương tiện, chưa có dữ liệu (TASK-012). */
        public IntercityLeg(UUID fromDestinationId, UUID toDestinationId, Integer durationMinutes) {
            this(fromDestinationId, toDestinationId, null, durationMinutes, null, null, null);
        }

        /** Có dòng trong bảng chặng liên tỉnh. */
        public boolean hasData() {
            return sourceName != null;
        }
    }
}
