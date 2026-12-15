package com.aitravelplanner.social.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SavedItineraryRepository extends JpaRepository<SavedItineraryEntity, UUID> {

    /** Lịch trình đã lưu của một tài khoản, lưu gần nhất trước. */
    @Query("select s from SavedItineraryEntity s where s.accountId = :accountId order by s.savedAt desc, s.id desc")
    Page<SavedItineraryEntity> findByAccount(@Param("accountId") UUID accountId, Pageable pageable);

    boolean existsByAccountIdAndItineraryId(UUID accountId, UUID itineraryId);

    Optional<SavedItineraryEntity> findByAccountIdAndItineraryId(UUID accountId, UUID itineraryId);

    /** Lưu idempotent, an toàn khi đua nhờ chỉ mục duy nhất {@code (account_id, itinerary_id)}. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO saved_itinerary (id, account_id, itinerary_id, saved_at) "
            + "VALUES (:id, :accountId, :itineraryId, :savedAt) "
            + "ON CONFLICT (account_id, itinerary_id) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("accountId") UUID accountId,
                       @Param("itineraryId") UUID itineraryId, @Param("savedAt") LocalDateTime savedAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from SavedItineraryEntity s where s.accountId = :accountId and s.itineraryId = :itineraryId")
    int deleteSaved(@Param("accountId") UUID accountId, @Param("itineraryId") UUID itineraryId);
}
