package com.aitravelplanner.trip.application;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * Cửa của module {@code trip} tới lịch trình đã lưu (TASK-016): {@code itinerary} implement, {@code trip} không phụ
 * thuộc lớp nào của {@code itinerary} (rule 03 luật 4). Gọi đồng bộ, tham gia giao dịch hiện tại.
 */
public interface TripItineraryPort {

    boolean hasItinerary(UUID tripId);

    /** Các chuyến đi trong lô đã có lịch trình — một truy vấn (không N+1). */
    Set<UUID> withItinerary(Collection<UUID> tripIds);
}
