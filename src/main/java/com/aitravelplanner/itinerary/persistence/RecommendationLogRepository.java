package com.aitravelplanner.itinerary.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface RecommendationLogRepository extends JpaRepository<RecommendationLogEntity, UUID> {

    /** Log của một tài khoản; thứ tự lấy từ {@link Pageable}. */
    Page<RecommendationLogEntity> findByAccountId(UUID accountId, Pageable pageable);

    Optional<RecommendationLogEntity> findByIdAndAccountId(UUID id, UUID accountId);
}
