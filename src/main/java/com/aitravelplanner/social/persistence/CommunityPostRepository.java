package com.aitravelplanner.social.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface CommunityPostRepository extends JpaRepository<CommunityPostEntity, UUID> {

    /** Bài của một tác giả (kể cả riêng tư), mới nhất trước; cùng thời điểm thì id (UUIDv7) lớn trước. */
    @Query("select p from CommunityPostEntity p where p.accountId = :accountId "
            + "order by p.createdAt desc, p.id desc")
    Page<CommunityPostEntity> findByAuthor(@Param("accountId") UUID accountId, Pageable pageable);

    /** News Feed: bài công khai, mới nhất trước. Lọc và phân trang tại CSDL. */
    @Query("select p from CommunityPostEntity p where p.isPublic = true order by p.createdAt desc, p.id desc")
    Page<CommunityPostEntity> findPublicFeed(Pageable pageable);

    /**
     * Duyệt lịch trình cộng đồng: chỉ bài công khai có gắn lịch trình. {@code itinerary_id} có khoá ngoại
     * {@code ON DELETE SET NULL} nên khác NULL ⇒ lịch trình còn tồn tại.
     */
    @Query("select p from CommunityPostEntity p where p.isPublic = true and p.itineraryId is not null "
            + "order by p.createdAt desc, p.id desc")
    Page<CommunityPostEntity> findPublicSharedItineraries(Pageable pageable);

    /** Có bài công khai nào chia sẻ lịch trình này không (API-32). */
    boolean existsByItineraryIdAndIsPublic(UUID itineraryId, boolean isPublic);
}
