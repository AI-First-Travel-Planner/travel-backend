package com.aitravelplanner.account.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Device token entity for push notifications
 */
@Entity
@Table(name = "device_token")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "FCM device token for push notifications")
public class DeviceTokenEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Account ID cannot be null")
    @Schema(description = "Associated account ID")
    private UUID accountId;

    @Column(name = "fcm_token", nullable = false, length = 512)
    @NotBlank(message = "FCM token cannot be blank")
    @Schema(description = "Firebase Cloud Messaging token")
    private String fcmToken;

    @Column(nullable = false, length = 32)
    @NotBlank(message = "Platform cannot be blank")
    @Schema(description = "Device platform (IOS, ANDROID, WEB)")
    private String platform;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Last update timestamp")
    private LocalDateTime updatedAt;
}