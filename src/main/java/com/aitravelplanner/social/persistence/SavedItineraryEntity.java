package com.aitravelplanner.social.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Saved itinerary entity
 */
@Entity
@Table(name = "saved_itinerary")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Saved itinerary")
public class SavedItineraryEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Account ID cannot be null")
    @Schema(description = "Account ID who saved")
    private UUID accountId;

    @Column(name = "itinerary_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Itinerary ID cannot be null")
    @Schema(description = "Saved itinerary ID")
    private UUID itineraryId;

    @Column(name = "saved_at", nullable = false, columnDefinition = "timestamp")
    @NotNull(message = "Saved date cannot be null")
    @Schema(description = "When itinerary was saved")
    private LocalDateTime savedAt;
}
