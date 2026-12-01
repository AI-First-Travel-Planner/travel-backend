package com.aitravelplanner.trip.application;

import com.aitravelplanner.trip.domain.PlanningSummary;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Cửa của module {@code trip} tới lượt tạo phương án (TASK-012; cách nối duyệt 13/11/2026). {@code planner} implement;
 * {@code trip} không phụ thuộc lớp nào của {@code planner} (rule 03 luật 4). Gọi đồng bộ, tham gia giao dịch hiện tại.
 */
public interface TripPlanningPort {

    /** Lượt tạo gần nhất chưa kết thúc vòng đời: đang chạy, hoặc xong và còn phương án chờ chọn. */
    Optional<PlanningSummary> planningOf(UUID tripId);

    /** Như {@link #planningOf} cho nhiều chuyến đi, một truy vấn (không N+1). */
    Map<UUID, PlanningSummary> planningOfAll(Collection<UUID> tripIds);

    /** Sửa thông tin cốt lõi của chuyến đi ⇒ huỷ job đang chạy ({@code trip_changed}) và bỏ phương án chờ chọn. */
    void cancelActive(UUID tripId);
}
