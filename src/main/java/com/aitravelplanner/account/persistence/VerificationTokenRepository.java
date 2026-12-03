package com.aitravelplanner.account.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface VerificationTokenRepository extends JpaRepository<VerificationTokenEntity, UUID> {

    /**
     * Find verification token by account ID and type
     */
    Optional<VerificationTokenEntity> findByAccountIdAndType(UUID accountId, String type);

    /**
     * Delete used tokens that have expired
     */
    void deleteByUsedAtIsNotNullAndExpiresAtBefore(LocalDateTime expiresAt);
}