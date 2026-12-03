package com.aitravelplanner.trip.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface InvitationRepository extends JpaRepository<InvitationEntity, UUID> {

    /**
     * Find invitations for a trip by status
     */
    List<InvitationEntity> findByTripIdAndStatus(UUID tripId, String status);

    /**
     * Find invitation by token hash
     */
    Optional<InvitationEntity> findByTokenHash(String tokenHash);

    /**
     * Find invitations for an email with pagination, ordered by creation date descending
     */
    Page<InvitationEntity> findByInviteeEmailAndStatusOrderByCreatedAtDesc(String inviteeEmail, String status, Pageable pageable);
}