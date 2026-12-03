package com.aitravelplanner.social.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface PostLikeRepository extends JpaRepository<PostLikeEntity, UUID> {

    /**
     * Count likes for a post
     */
    long countByPostId(UUID postId);

    /**
     * Check if an account has liked a post
     */
    boolean existsByPostIdAndAccountId(UUID postId, UUID accountId);

    /**
     * Find like record for an account and post
     */
    Optional<PostLikeEntity> findByPostIdAndAccountId(UUID postId, UUID accountId);
}