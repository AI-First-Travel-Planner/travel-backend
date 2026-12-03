package com.aitravelplanner.account.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DeviceTokenRepository extends JpaRepository<DeviceTokenEntity, UUID> {

    /**
     * Find device token by account ID and FCM token
     */
    Optional<DeviceTokenEntity> findByAccountIdAndFcmToken(UUID accountId, String fcmToken);

    /**
     * Find all device tokens for an account
     */
    List<DeviceTokenEntity> findByAccountId(UUID accountId);
}