package com.aitravelplanner.itinerary.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface PlaceImageRepository extends JpaRepository<PlaceImageEntity, UUID> {

    /**
     * Find all images for a place
     */
    List<PlaceImageEntity> findByPlaceId(UUID placeId);

    /**
     * Delete all images for a place
     */
    void deleteByPlaceId(UUID placeId);

    List<PlaceImageEntity> findByPlaceIdInOrderByCreatedAtAsc(Collection<UUID> placeIds);

    void deleteByPlaceIdInAndSource(Collection<UUID> placeIds, String source);
}