package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.itinerary.domain.CustomPlaceInput;
import com.aitravelplanner.itinerary.persistence.ItineraryCustomPlaceEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryCustomPlaceRepository;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.Place.PriceUnit;
import com.aitravelplanner.place.domain.PlaceOrigin;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Nơi người dùng tự thêm dưới dạng {@link Place} ({@code place-api.md} v0.7 §3.8 — TASK-170). Luôn theo chuyến đi; tên, địa
 * chỉ, toạ độ không vào nhật ký (§3.14 {@code itinerary-api.md}).
 */
@Component
class CustomPlaces {

    private static final String SOURCE = "Người dùng thêm";

    private final ItineraryCustomPlaceRepository rows;

    CustomPlaces(ItineraryCustomPlaceRepository rows) {
        this.rows = rows;
    }

    /** Nơi tự thêm của một chuyến theo id; {@code destinationId} là điểm đến đã lưu. */
    Map<UUID, Place> ofTrip(UUID tripId) {
        return ofTrips(List.of(tripId)).getOrDefault(tripId, Map.of());
    }

    /** Theo id chuyến, một truy vấn cho cả lô. Chuyến không có nơi tự thêm ⇒ không có khoá. */
    Map<UUID, Map<UUID, Place>> ofTrips(Collection<UUID> tripIds) {
        if (tripIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Map<UUID, Place>> out = new HashMap<>();
        rows.findByTripIdIn(tripIds).forEach(e -> out.computeIfAbsent(e.getTripId(), k -> new HashMap<>())
                .put(e.getId(), place(e)));
        return out;
    }

    /** Id mọi nơi tự thêm của chuyến, kể cả nơi đã bỏ khỏi lịch. */
    Set<UUID> idsOfTrip(UUID tripId) {
        return ofTrip(tripId).keySet();
    }

    /** Lưu một nơi mới trong giao dịch của người gọi, trả id. {@code input} phải không có lỗi. */
    UUID create(UUID tripId, UUID destinationId, CustomPlaceInput input, Instant now) {
        UUID id = UuidV7.next();
        rows.saveAndFlush(ItineraryCustomPlaceEntity.of(id, tripId, destinationId, input.origin().value(),
                input.kind().value(), input.name(), input.address(), input.lat(), input.lng(), now));
        return id;
    }

    /**
     * Lưu điểm đến gần nhất của các nơi tự thêm (§6.1), trong giao dịch của người gọi. Id không phải nơi tự thêm của chuyến thì
     * bỏ qua.
     *
     * @param dateByPlace      ngày của từng nơi trong lịch, nơi ở nhiều ngày thì ngày muộn nhất
     * @param destinationOfDay điểm đến của từng ngày
     */
    void saveDestinations(UUID tripId, Map<UUID, LocalDate> dateByPlace, Map<LocalDate, UUID> destinationOfDay) {
        if (dateByPlace.isEmpty()) {
            return;
        }
        List<ItineraryCustomPlaceEntity> moved = new ArrayList<>();
        for (ItineraryCustomPlaceEntity e : rows.findByTripIdAndIdIn(tripId, dateByPlace.keySet())) {
            UUID destination = destinationOfDay.get(dateByPlace.get(e.getId()));
            if (destination != null && !e.getDestinationId().equals(destination)) {
                e.moveTo(destination);
                moved.add(e);
            }
        }
        rows.saveAllAndFlush(moved);
    }

    private static Place place(ItineraryCustomPlaceEntity e) {
        PlaceType type = PlaceType.parse(e.getKind()).orElseThrow();
        Place.Coordinates coordinates = e.getLat() == null ? null
                : new Place.Coordinates(BigDecimal.valueOf(e.getLat()), BigDecimal.valueOf(e.getLng()));
        PriceUnit unit = type == PlaceType.LODGING ? PriceUnit.PER_ROOM_NIGHT : PriceUnit.PER_PERSON;
        return new Place(e.getId(), e.getDestinationId(), type, e.getName(), coordinates, List.of(), null,
                new Place.OpeningHours(DataStatus.UNKNOWN, null, List.of(), null, null),
                new Place.VisitDuration(null, DataStatus.UNKNOWN, null, null),
                new Place.PlacePrice(null, DataStatus.UNKNOWN, unit, true, null, null), null, null, null, SOURCE, null,
                e.getAddress(), null, null, null, null, List.of(), PlaceOrigin.parse(e.getOrigin()).orElseThrow());
    }
}
