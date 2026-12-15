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
public interface SocialFollowRepository extends JpaRepository<SocialFollowEntity, UUID> {

    boolean existsByFollowerIdAndFollowingId(UUID followerId, UUID followingId);

    Optional<SocialFollowEntity> findByFollowerIdAndFollowingId(UUID followerId, UUID followingId);

    long countByFollowingId(UUID followingId);

    long countByFollowerId(UUID followerId);

    /** Người đang theo dõi {@code accountId}, mới theo dõi trước. */
    @Query("select f from SocialFollowEntity f where f.followingId = :accountId order by f.createdAt desc, f.id desc")
    Page<SocialFollowEntity> findFollowers(@Param("accountId") UUID accountId, Pageable pageable);

    /** Những người {@code accountId} đang theo dõi, mới theo dõi trước. */
    @Query("select f from SocialFollowEntity f where f.followerId = :accountId order by f.createdAt desc, f.id desc")
    Page<SocialFollowEntity> findFollowing(@Param("accountId") UUID accountId, Pageable pageable);

    /** Tài khoản có tồn tại không (khoá ngoại của {@code social_follow} trỏ tới {@code account}). */
    @Query(value = "SELECT EXISTS (SELECT 1 FROM account WHERE id = :accountId)", nativeQuery = true)
    boolean accountExists(@Param("accountId") UUID accountId);

    /** Theo dõi idempotent, an toàn khi đua nhờ chỉ mục duy nhất {@code (follower_id, following_id)}. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO social_follow (id, follower_id, following_id, created_at) "
            + "VALUES (:id, :followerId, :followingId, :createdAt) "
            + "ON CONFLICT (follower_id, following_id) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("followerId") UUID followerId,
                       @Param("followingId") UUID followingId, @Param("createdAt") LocalDateTime createdAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from SocialFollowEntity f where f.followerId = :followerId and f.followingId = :followingId")
    int deleteRelation(@Param("followerId") UUID followerId, @Param("followingId") UUID followingId);
}
