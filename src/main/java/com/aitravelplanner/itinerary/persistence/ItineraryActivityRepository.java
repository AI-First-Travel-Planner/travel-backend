package com.aitravelplanner.itinerary.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalTime;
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

    @Query(value = "select a.id from itinerary_activity a join itinerary_day d on d.id = a.day_id "
            + "join itinerary i on i.id = d.itinerary_id where i.trip_id = :tripId", nativeQuery = true)
    List<UUID> findIdsByTripId(@Param("tripId") UUID tripId);

    /**
     * Hoạt động có dữ liệu người dùng gắn vào, của một lịch (TASK-190). Không trả entity: hoạt động ghim trong phương án mới
     * giữ id cũ, entity cũ còn trong phiên sẽ làm lần ghi sau báo trùng id.
     */
    @Query("select a.id as id, a.placeId as placeId, d.dayDate as date, a.startTime as start, a.note as note, "
            + "a.budgetVnd as budgetVnd, a.backupPlaceId as backupPlaceId from ItineraryActivityEntity a join ItineraryDayEntity d on d.id = a.dayId "
            + "where d.itineraryId = :itineraryId and (a.note is not null or a.budgetVnd is not null "
            + "or a.backupPlaceId is not null)")
    List<Attached> findAttached(@Param("itineraryId") UUID itineraryId);

    interface Attached {
        UUID getId();

        UUID getPlaceId();

        LocalDate getDate();

        LocalTime getStart();

        String getNote();

        Long getBudgetVnd();

        UUID getBackupPlaceId();
    }

    /** Trong {@code placeIds}, các nơi đang làm dự phòng (TASK-191 FR-T191-6). */
    @Query("select distinct a.backupPlaceId from ItineraryActivityEntity a where a.backupPlaceId in :placeIds")
    List<UUID> findBackupPlaceIdsIn(@Param("placeIds") Collection<UUID> placeIds);

    @Query("select distinct a.placeId from ItineraryActivityEntity a where a.placeId in :placeIds")
    List<UUID> findPlaceIdsIn(@Param("placeIds") Collection<UUID> placeIds);
}
