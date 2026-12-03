package com.aitravelplanner.trip.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Trip member entity
 */
@Entity
@Table(name = "trip_member")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Member of a trip")
public class TripMemberEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "trip_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Trip ID cannot be null")
    @Schema(description = "Trip ID")
    private UUID tripId;

    @Column(name = "account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Account ID cannot be null")
    @Schema(description = "Account ID of member")
    private UUID accountId;

    @Column(nullable = false, length = 32)
    @NotBlank(message = "Role cannot be blank")
    @Builder.Default
    @Schema(description = "Member role (OWNER, EDITOR, MEMBER)")
    private String role = "MEMBER";

    @Column(name = "joined_at", nullable = false, columnDefinition = "timestamp")
    @NotNull(message = "Joined date cannot be null")
    @Schema(description = "When member joined trip")
    private LocalDateTime joinedAt;
}
