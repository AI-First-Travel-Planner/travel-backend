package com.aitravelplanner.chat.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ChatConversationRepository extends JpaRepository<ChatConversationEntity, UUID> {

    /**
     * Find chat conversation for a trip (one conversation per trip)
     */
    Optional<ChatConversationEntity> findByTripId(UUID tripId);

    /**
     * Find chat conversations initiated by an account with pagination, ordered by creation date descending
     */
    Page<ChatConversationEntity> findByInitiatedByAccountIdOrderByCreatedAtDesc(UUID accountId, Pageable pageable);
}