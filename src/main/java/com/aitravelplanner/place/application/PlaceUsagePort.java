package com.aitravelplanner.place.application;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * Cửa của module {@code place} hỏi địa điểm nào đang được dùng (TASK-020 FR-T020-5). {@code itinerary} và
 * {@code planner} implement trên bảng của mình; {@code place} không đọc bảng module khác (rule 03 luật 4).
 * Gọi đồng bộ, tham gia giao dịch hiện tại.
 */
public interface PlaceUsagePort {

    /** Trong {@code placeIds}, các id đang được dùng — số truy vấn không phụ thuộc số id. */
    Set<UUID> inUse(Collection<UUID> placeIds);
}
