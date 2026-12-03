package com.aitravelplanner.account.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Refresh token entity for long-term authentication
 */
@Entity
@Table(name = "refresh_token")
@Schema(description = "Refresh token entity for long-term authentication")
public class RefreshTokenEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Account ID cannot be null")
    @Schema(description = "Associated account ID")
    private UUID accountId;

    @Column(nullable = false, length = 512)
    @NotBlank(message = "Token hash cannot be blank")
    @Schema(description = "Hash of the refresh token")
    private String tokenHash;

    @Column(name = "device_info", length = 500)
    @Schema(description = "Device information for this token")
    private String deviceInfo;

    @Column(name = "expires_at", nullable = false, columnDefinition = "timestamp")
    @NotNull(message = "Expiry date cannot be null")
    @Schema(description = "Token expiration time")
    private LocalDateTime expiresAt;

    @Column(nullable = false)
    @Schema(description = "Whether token is revoked")
    private boolean revoked = false;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;

    public RefreshTokenEntity() {
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public void setAccountId(UUID accountId) {
        this.accountId = accountId;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public void setTokenHash(String tokenHash) {
        this.tokenHash = tokenHash;
    }

    public String getDeviceInfo() {
        return deviceInfo;
    }

    public void setDeviceInfo(String deviceInfo) {
        this.deviceInfo = deviceInfo;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public boolean isRevoked() {
        return revoked;
    }

    public void setRevoked(boolean revoked) {
        this.revoked = revoked;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
