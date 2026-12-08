package com.aitravelplanner.itinerary.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** {@code itinerary_leg}. */
public interface ItineraryLegRepository extends JpaRepository<ItineraryLegEntity, UUID> {

    List<ItineraryLegEntity> findByDayIdIn(Collection<UUID> dayIds);

    /** Bỏ chặng nội thành của các ngày bị sửa tay (TASK-030 FR-T030-10); chặng liên tỉnh giữ. */
    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM ItineraryLegEntity l WHERE l.dayId IN :dayIds AND l.scope = 'intracity'")
    int deleteIntracityByDayIdIn(@Param("dayIds") Collection<UUID> dayIds);
}
