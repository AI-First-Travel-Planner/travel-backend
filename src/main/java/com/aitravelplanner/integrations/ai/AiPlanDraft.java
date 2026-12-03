package com.aitravelplanner.integrations.ai;

import java.util.List;

/** Ứng viên lịch trình AI trả về — chưa được tin; luôn qua bộ kiểm ràng buộc trước khi lưu (rule 07). */
public record AiPlanDraft(List<Day> days) {

    public record Day(Integer dayNumber, String title, List<Item> activities) {
    }

    /** {@code placeId} là mã ngắn đã cấp trong request; giờ dạng "HH:mm". */
    public record Item(String placeId, String startTime, String endTime, String note) {
    }
}
