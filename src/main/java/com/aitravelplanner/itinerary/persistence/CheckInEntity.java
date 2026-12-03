package com.aitravelplanner.itinerary.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Check-in entity
 */
@Entity
@Table(name = "check_in")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "User check-in at a place")
public class CheckInEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "activity_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Activity ID cannot be null")
    @Schema(description = "Associated activity ID")
    private UUID activityId;

    @Column(name = "account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Account ID cannot be null")
    @Schema(description = "Account ID of person checking in")
    private UUID accountId;

    @Column(name = "checked_in_at", nullable = false, columnDefinition = "timestamp")
    @NotNull(message = "Check-in time cannot be null")
    @Schema(description = "Check-in timestamp")
    private LocalDateTime checkedInAt;

    @Column(name = "media_count")
    @Min(value = 0, message = "Media count must be non-negative")
    @Builder.Default
    @Schema(description = "Number of media files attached")
    private Integer mediaCount = 0;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;
}
