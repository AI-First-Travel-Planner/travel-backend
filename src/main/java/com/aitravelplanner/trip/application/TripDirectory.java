package com.aitravelplanner.trip.application;

import com.aitravelplanner.trip.domain.Destination;
import com.aitravelplanner.trip.domain.Trip;
import com.aitravelplanner.trip.persistence.TripEntity;
import com.aitravelplanner.trip.persistence.TripRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Đọc chuyến đi theo id, không kiểm chủ (TASK-054): chỉ cho module đã tự kiểm quyền xem, như chuyến được chia sẻ
 * ({@code community-api.md} §2). Mọi đường của chủ chuyến vẫn đi qua {@link TripService}.
 */
@Service
public class TripDirectory {

    private final TripRepository trips;
    private final DestinationService destinations;
    private final TransactionTemplate tx;

    public TripDirectory(TripRepository trips, DestinationService destinations, TransactionTemplate tx) {
        this.trips = trips;
        this.destinations = destinations;
        this.tx = tx;
    }

    /** Chuyến của các id, một truy vấn; id không có ⇒ không có khoá. */
    public Map<UUID, Trip> findAll(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> names = destinations.all().stream()
                .collect(Collectors.toMap(Destination::id, Destination::name));
        return tx.execute(s -> {
            Map<UUID, Trip> out = new LinkedHashMap<>();
            for (TripEntity e : trips.findAllById(ids)) {
                out.put(e.getId(), e.toDomain(names));
            }
            return out;
        });
    }

    /** Chuyến của {@code accountId} có ngày {@code day} trong khoảng ngày đi (gợi ý nơi check-in, TASK-187). */
    public List<Trip> ongoing(UUID accountId, LocalDate day) {
        Map<UUID, String> names = destinations.all().stream()
                .collect(Collectors.toMap(Destination::id, Destination::name));
        return tx.execute(s -> trips.findOngoing(accountId, day).stream().map(e -> e.toDomain(names)).toList());
    }

    /** Id chuyến có điểm đến {@code destinationId} (lọc bảng tin, TASK-056); điểm đến không có ⇒ rỗng. */
    public Set<UUID> tripIdsWithDestination(UUID destinationId) {
        return tx.execute(s -> new HashSet<>(trips.findIdsByDestinationId(destinationId)));
    }
}
