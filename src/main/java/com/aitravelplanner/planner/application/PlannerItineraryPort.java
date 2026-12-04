package com.aitravelplanner.planner.application;

import com.aitravelplanner.planner.domain.RetainedActivity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Cổng {@code planner} đọc lịch trình đã lưu khi tạo job (TASK-023 FR-T023-1); {@code itinerary} triển khai, chỉ đọc
 * bảng của mình (rule 03 luật 4). Gọi trong giao dịch tạo job, sau khi đã khoá chuyến đi.
 */
public interface PlannerItineraryPort {

    /**
     * @return rỗng ⇒ chuyến đi chưa có lịch trình (job {@code initial}); có ⇒ hoạt động đã ghim hoặc đã sửa tay, theo
     *         ngày rồi giờ bắt đầu, có thể là danh sách rỗng (job {@code regenerate})
     */
    Optional<List<RetainedActivity>> retainedFor(UUID tripId);
}
