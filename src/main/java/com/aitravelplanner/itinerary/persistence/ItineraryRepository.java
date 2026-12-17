package com.aitravelplanner.itinerary.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** {@code itinerary}. */
public interface ItineraryRepository extends JpaRepository<ItineraryEntity, UUID> {

    Optional<ItineraryEntity> findByTripId(UUID tripId);

    boolean existsByTripId(UUID tripId);

    /** Lịch trình của nhiều chuyến đi trong một truy vấn (TASK-054). */
    List<ItineraryEntity> findByTripIdIn(Collection<UUID> tripIds);

    /** Chuyến đi nào trong lô đã có lịch trình — một truy vấn cho cả trang (không N+1). */
    @Query("select i.tripId from ItineraryEntity i where i.tripId in :tripIds")
    List<UUID> findTripIdsWithItinerary(@Param("tripIds") Collection<UUID> tripIds);

    /**
     * Trong {@code placeIds}, các địa điểm có trong gợi ý chưa xếp, lựa chọn lưu trú của lịch trình hoặc lựa chọn ăn
     * uống của ngày (TASK-029 FR-T029-4). Chỉ lệnh {@code load} gọi.
     */
    @Query(value = "select distinct p.id from ("
            + "select jsonb_path_query(i.unscheduled_suggestions, '$[*].place.id') #>> '{}' as id from itinerary i "
            + "union all select jsonb_path_query(i.lodging_options, '$[*].choices[*].place.id') #>> '{}' "
            + "from itinerary i "
            + "union all select jsonb_path_query(d.dining_options, '$[*].place.id') #>> '{}' from itinerary_day d) p "
            + "where p.id = any(cast(:placeIds as text[]))", nativeQuery = true)
    List<String> findJsonPlaceIdsIn(@Param("placeIds") String[] placeIds);
}
