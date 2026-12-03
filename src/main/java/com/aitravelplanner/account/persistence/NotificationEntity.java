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

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Notification entity
 */
@Entity
@Table(name = "notification")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "User notification")
public class NotificationEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Account ID cannot be null")
    @Schema(description = "Associated account ID")
    private UUID accountId;

    @Column(nullable = false, length = 50)
    @NotBlank(message = "Type cannot be blank")
    @Schema(description = "Notification type (TRIP_INVITE, TRIP_UPDATE, COMMENT, LIKE, FOLLOW, MESSAGE, SYSTEM)")
    private String type;

    @Column(nullable = false, length = 255)
    @NotBlank(message = "Title cannot be blank")
    @Schema(description = "Notification title")
    private String title;

    @Column(columnDefinition = "TEXT")
    @Schema(description = "Notification content")
    private String content;

    @Column(name = "ref_type", length = 50)
    @Schema(description = "Reference resource type")
    private String refType;

    @Column(name = "ref_id", columnDefinition = "uuid")
    @Schema(description = "Reference resource ID")
    private UUID refId;

    @Column(name = "is_read", nullable = false)
    @Builder.Default
    @Schema(description = "Whether notification is read")
    private boolean isRead = false;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;
}
