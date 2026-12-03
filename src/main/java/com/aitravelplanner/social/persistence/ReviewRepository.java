package com.aitravelplanner.social.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ReviewRepository extends JpaRepository<ReviewEntity, UUID> {

    /**
     * Find reviews for a place with pagination, ordered by creation date descending
     */
    Page<ReviewEntity> findByPlaceIdOrderByCreatedAtDesc(UUID placeId, Pageable pageable);

    /**
     * Find review by account and place (one review per person per place)
     */
    Optional<ReviewEntity> findByAccountIdAndPlaceId(UUID accountId, UUID placeId);

    /**
     * Calculate average rating for a place
     */
    @Query("SELECT AVG(r.rating) FROM ReviewEntity r WHERE r.placeId = :placeId")
    Double getAverageRating(@Param("placeId") UUID placeId);
}