package com.aitravelplanner.social.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PostLikeRepository extends JpaRepository<PostLikeEntity, UUID> {

    /** Số lượt thích của một bài. */
    long countByPostId(UUID postId);

    /** Người này đã thích bài chưa. */
    boolean existsByPostIdAndAccountId(UUID postId, UUID accountId);

    Optional<PostLikeEntity> findByPostIdAndAccountId(UUID postId, UUID accountId);

    /** Số lượt thích theo bài cho cả trang — một truy vấn, không N+1. */
    @Query("select l.postId as postId, count(l) as total from PostLikeEntity l "
            + "where l.postId in :postIds group by l.postId")
    List<PostCount> countByPostIds(@Param("postIds") Collection<UUID> postIds);

    /** Trong {@code postIds}, những bài {@code accountId} đã thích. */
    @Query("select l.postId from PostLikeEntity l where l.accountId = :accountId and l.postId in :postIds")
    List<UUID> findLikedPostIds(@Param("accountId") UUID accountId, @Param("postIds") Collection<UUID> postIds);

    /**
     * Thích idempotent và an toàn khi đua: ràng buộc duy nhất {@code (post_id, account_id)} + {@code ON CONFLICT DO
     * NOTHING} nên hai yêu cầu đồng thời không làm vỡ giao dịch (không 500).
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO post_like (id, post_id, account_id, created_at) "
            + "VALUES (:id, :postId, :accountId, :createdAt) ON CONFLICT (post_id, account_id) DO NOTHING",
            nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("postId") UUID postId, @Param("accountId") UUID accountId,
                       @Param("createdAt") LocalDateTime createdAt);

    /** Xoá lượt thích; trả số dòng đã xoá (0 nếu chưa thích). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from PostLikeEntity l where l.postId = :postId and l.accountId = :accountId")
    int deleteByPostIdAndAccountId(@Param("postId") UUID postId, @Param("accountId") UUID accountId);

    interface PostCount {
        UUID getPostId();

        long getTotal();
    }
}
