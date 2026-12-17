package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.trip.domain.Trip;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

    /**
     * Lịch trình theo id chuyến; chuyến không còn lịch ⇒ không có trong {@code views}. Lịch trình không dựng được
     * (địa điểm bị gỡ, OQ-BE-12) ⇒ id trong {@code unreadable}, chuyến khác vẫn đọc được.
     */
    public Result readAll(List<Trip> trips) {
        if (trips.isEmpty()) {
            return new Result(Map.of(), Set.of());
        }
        return tx.execute(s -> {
            Set<UUID> unreadable = new HashSet<>();
            Map<UUID, ItineraryView> views = itineraries.viewAll(trips, unreadable);
            return new Result(views, Set.copyOf(unreadable));
        });
    }

    public record Result(Map<UUID, ItineraryView> views, Set<UUID> unreadable) {
    }
}
