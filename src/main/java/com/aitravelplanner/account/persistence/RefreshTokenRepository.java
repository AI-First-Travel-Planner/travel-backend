package com.aitravelplanner.account.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshTokenEntity, UUID> {

    /**
     * Find all refresh tokens for an account that haven't expired
     */
    List<RefreshTokenEntity> findByAccountIdAndExpiresAtAfter(UUID accountId, LocalDateTime expiresAt);

    /**
     * Find all non-revoked refresh tokens
     */
    List<RefreshTokenEntity> findByRevokedFalse();

    /**
     * Delete expired refresh tokens
     */
    void deleteByExpiresAtBefore(LocalDateTime expiresAt);
}