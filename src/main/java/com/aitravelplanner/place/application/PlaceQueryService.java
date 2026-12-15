package com.aitravelplanner.place.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.itinerary.domain.GeoDistance;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.domain.Destination;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Truy vấn địa điểm cho các module gợi ý, đánh giá, hỗ trợ trong chuyến — chỉ đọc qua {@link PlaceService} (bảng
 * {@code place} của TASK-020, nguồn mock hoặc CSDL theo {@code INTEGRATION_PLACES}); không có bảng địa điểm riêng
 * (rule 03 luật 4). Toạ độ người dùng gửi chỉ dùng trong lần gọi, không lưu, không log (rule 04).
 */
@Service
public class PlaceQueryService {

    /** Đánh giá giảm dần → số lượt giảm dần → thiếu đánh giá cuối → id tăng dần (CQ-PL-01). */
    private static final Comparator<Place> TOP_ORDER = Comparator
            .comparing(Place::rating, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Place::ratingCount, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Place::id);

    private final PlaceService places;
    private final DestinationService destinations;

    public PlaceQueryService(PlaceService places, DestinationService destinations) {
        this.places = places;
        this.destinations = destinations;
    }

    /** Địa điểm + khoảng cách đường chim bay (mét, làm tròn) tới toạ độ người dùng gửi. */
    public record Nearby(Place place, int distanceMeters) {
    }

    public Optional<Place> find(UUID placeId) {
        return Optional.ofNullable(places.activePlacesById(allDestinationIds()).get(placeId));
    }

    /** @throws ApiException {@code PLACE_NOT_FOUND} khi không có địa điểm đang dùng với id này */
    public Place require(UUID placeId) {
        return find(placeId).orElseThrow(() -> new ApiException(ErrorCode.PLACE_NOT_FOUND));
    }

    /** Địa điểm theo loại của một điểm đến, đánh giá cao trước. */
    public List<Place> topByType(UUID destinationId, PlaceType type) {
        return places.placesOf(destinationId).stream()
                .filter(p -> p.type() == type)
                .sorted(TOP_ORDER)
                .toList();
    }

    /**
     * Địa điểm có toạ độ trong bán kính, gần trước. {@code destinationIds = null} ⇒ mọi điểm đến; rỗng ⇒ không có kết quả.
     */
    public List<Nearby> findNearby(double lat, double lng, double radiusMeters, int limit,
                                   Collection<UUID> destinationIds) {
        Collection<UUID> scope = destinationIds == null ? allDestinationIds() : destinationIds;
        Set<UUID> unique = new LinkedHashSet<>(scope);
        return places.activePlacesById(unique).values().stream()
                .filter(p -> p.coordinates() != null && p.coordinates().lat() != null && p.coordinates().lng() != null)
                .map(p -> new Nearby(p, (int) Math.round(GeoDistance.meters(lat, lng,
                        p.coordinates().lat().doubleValue(), p.coordinates().lng().doubleValue()))))
                .filter(n -> n.distanceMeters() <= radiusMeters)
                .sorted(Comparator.comparingInt(Nearby::distanceMeters).thenComparing(n -> n.place().id()))
                .limit(limit)
                .toList();
    }

    private List<UUID> allDestinationIds() {
        return destinations.all().stream().map(Destination::id).toList();
    }
}
