package com.aitravelplanner.itinerary.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** {@code itinerary_activity}. */
public interface ItineraryActivityRepository extends JpaRepository<ItineraryActivityEntity, UUID> {

    List<ItineraryActivityEntity> findByDayIdInOrderByStartTimeAscEndTimeAsc(Collection<UUID> dayIds);

    /** Trong {@code placeIds}, các địa điểm có trong lịch trình đã lưu (TASK-020 FR-T020-5). */
    /** Id chuyến có hoạt động ở {@code placeId} trong lịch hiện tại (TASK-065). */
    @Query(value = "select distinct i.trip_id from itinerary_activity a join itinerary_day d on d.id = a.day_id "
            + "join itinerary i on i.id = d.itinerary_id where a.place_id = :placeId", nativeQuery = true)
    List<UUID> findTripIdsByPlaceId(@Param("placeId") UUID placeId);

    @Query("select distinct a.placeId from ItineraryActivityEntity a where a.placeId in :placeIds")
    List<UUID> findPlaceIdsIn(@Param("placeIds") Collection<UUID> placeIds);
}
