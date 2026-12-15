package com.aitravelplanner.social.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface VoteRepository extends JpaRepository<VoteEntity, UUID> {

    /**
     * Find votes for a resource (post, comment, etc.)
     */
    List<VoteEntity> findByResourceIdAndResourceType(UUID resourceId, String resourceType);

    /**
     * Find vote by an account for a resource
     */
    Optional<VoteEntity> findByResourceIdAndResourceTypeAndAccountId(UUID resourceId, String resourceType, UUID accountId);
}