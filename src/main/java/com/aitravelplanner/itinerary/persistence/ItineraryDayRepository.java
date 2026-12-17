package com.aitravelplanner.itinerary.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/** {@code itinerary_day}. */
public interface ItineraryDayRepository extends JpaRepository<ItineraryDayEntity, UUID> {

    List<ItineraryDayEntity> findByItineraryIdOrderByDayIndexAsc(UUID itineraryId);

    /** Ngày của nhiều lịch trình trong một truy vấn (TASK-054, không N+1). */
    List<ItineraryDayEntity> findByItineraryIdInOrderByDayIndexAsc(java.util.Collection<UUID> itineraryIds);

    /** Thay lịch trình: xoá mọi ngày; hoạt động và chặng mất theo FK cascade. */
    @Modifying(flushAutomatically = true)
    @Query(value = "DELETE FROM itinerary_day WHERE itinerary_id = :itineraryId", nativeQuery = true)
    int deleteByItineraryId(@Param("itineraryId") UUID itineraryId);
}
