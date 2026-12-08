package com.aitravelplanner.planner.domain;

/**
 * Thời gian chặng nội thành giữa hai địa điểm, dùng khi xếp giờ (TASK-030 FR-T030-7). Bộ xếp giờ chỉ đọc; nguồn
 * (lưu đệm, dịch vụ tuyến) do pipeline cấp.
 */
@FunctionalInterface
public interface LegTimes {

    /** Không biết chặng nào ⇒ bộ xếp giờ dùng khoảng đệm (như trước TASK-030). */
    LegTimes UNKNOWN = (from, to) -> null;

    /** @return phút ≥ 0, {@code null} khi chưa xác định */
    Integer minutes(SchedulablePlace from, SchedulablePlace to);
}
