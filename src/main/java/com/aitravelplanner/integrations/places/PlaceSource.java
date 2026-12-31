package com.aitravelplanner.integrations.places;

import com.aitravelplanner.place.domain.Place;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Adapter nguồn dữ liệu địa điểm (INT-02, architecture §5). Bản mock (ADR-E07) và bản thật đọc CSDL
 * ({@code DbPlaceSource}, ADR-E04, TASK-021). Module nghiệp vụ không gọi trực tiếp — đi qua {@code PlaceService} (rule 03 luật 4).
 */
public interface PlaceSource {

    /** Mọi địa điểm của một điểm đến; điểm đến không có dữ liệu ⇒ danh sách rỗng. */
    List<Place> placesOf(UUID destinationId);

    /**
     * Như {@link #placesOf}, thêm địa điểm đã ẩn (bị bỏ khỏi tệp nạp khi còn được tham chiếu, TASK-029) — chỉ dùng để
     * đọc lịch trình, phương án đã có. Nguồn không có khái niệm ẩn trả như {@link #placesOf}.
     */
    default List<Place> placesIncludingRetiredOf(UUID destinationId) {
        return placesOf(destinationId);
    }

    /** Địa điểm theo id, kể cả đã ẩn, tìm trong {@code destinationIds}; id không có thì bỏ qua (TASK-191 §6.3). */
    default List<Place> placesIncludingRetired(Collection<UUID> placeIds, Collection<UUID> destinationIds) {
        return destinationIds.stream().flatMap(d -> placesIncludingRetiredOf(d).stream())
                .filter(p -> placeIds.contains(p.id())).toList();
    }

    /** Địa điểm chưa ẩn theo id, tìm trong {@code destinationIds}; id không có hoặc đã ẩn thì bỏ qua (BUG-017). */
    default List<Place> activePlaces(Collection<UUID> placeIds, Collection<UUID> destinationIds) {
        return destinationIds.stream().flatMap(d -> placesOf(d).stream())
                .filter(p -> placeIds.contains(p.id())).toList();
    }
}
