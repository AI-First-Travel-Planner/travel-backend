package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.trip.domain.Trip;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Lịch trình hiện tại của chuyến được chia sẻ (TASK-054, R-08.2): cùng phép tính với {@code GET …/itinerary}, không
 * kiểm chủ, đọc theo lô. Người gọi tự kiểm quyền xem và tự bỏ phần không công bố ({@code community-api.md} §3.4).
 */
@Service
public class SharedItineraryReader {

    private final ItineraryService itineraries;
    private final TransactionTemplate tx;

    public SharedItineraryReader(ItineraryService itineraries, TransactionTemplate tx) {
        this.itineraries = itineraries;
        this.tx = tx;
    }

    /** Lịch trình theo id chuyến; chuyến không còn lịch ⇒ không có khoá. */
    public Map<UUID, ItineraryView> readAll(List<Trip> trips) {
        if (trips.isEmpty()) {
            return Map.of();
        }
        return tx.execute(s -> itineraries.viewAll(trips));
    }
}
