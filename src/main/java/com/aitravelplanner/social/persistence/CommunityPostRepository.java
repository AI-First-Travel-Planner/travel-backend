package com.aitravelplanner.social.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface CommunityPostRepository extends JpaRepository<CommunityPostEntity, UUID> {

    /**
     * Find community posts by author with pagination, ordered by creation date descending
     */
    Page<CommunityPostEntity> findByAccountIdOrderByCreatedAtDesc(UUID accountId, Pageable pageable);

    /**
     * Find public community posts with pagination, ordered by creation date descending
     */
    Page<CommunityPostEntity> findByIsPublicOrderByCreatedAtDesc(boolean isPublic, Pageable pageable);

    /** Có bài công khai nào chia sẻ lịch trình này không (API-32). */
    boolean existsByItineraryIdAndIsPublic(UUID itineraryId, boolean isPublic);
}