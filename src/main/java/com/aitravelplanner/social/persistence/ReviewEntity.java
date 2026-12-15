package com.aitravelplanner.social.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Review entity
 */
@Entity
@Table(name = "review")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Review of a place")
public class ReviewEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Account ID cannot be null")
    @Schema(description = "Reviewer account ID")
    private UUID accountId;

    @Column(name = "place_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Place ID cannot be null")
    @Schema(description = "Reviewed place ID")
    private UUID placeId;

    @Column(nullable = false)
    @NotNull(message = "Rating cannot be null")
    @DecimalMin(value = "1.0", message = "Rating must be at least 1")
    @DecimalMax(value = "5.0", message = "Rating must be at most 5")
    @Schema(description = "Rating (1-5)")
    private BigDecimal rating;

    @Column(columnDefinition = "TEXT")
    @Schema(description = "Review content")
    private String content;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Last update timestamp")
    private LocalDateTime updatedAt;
}
