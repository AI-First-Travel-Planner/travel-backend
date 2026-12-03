package com.aitravelplanner.account.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface UserFollowRepository extends JpaRepository<UserFollowEntity, UUID> {

    /**
     * Find all accounts followed by a user (followers)
     */
    List<UserFollowEntity> findByFollowerId(UUID followerId);

    /**
     * Find all accounts following a user (following)
     */
    List<UserFollowEntity> findByFollowingId(UUID followingId);

    /**
     * Check if a user follows another user
     */
    boolean existsByFollowerIdAndFollowingId(UUID followerId, UUID followingId);
}