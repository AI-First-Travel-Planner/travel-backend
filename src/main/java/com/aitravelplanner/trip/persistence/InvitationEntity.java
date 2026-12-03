package com.aitravelplanner.trip.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.Email;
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
 * Trip invitation entity
 */
@Entity
@Table(name = "invitation")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Trip invitation")
public class InvitationEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "trip_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Trip ID cannot be null")
    @Schema(description = "Trip ID")
    private UUID tripId;

    @Column(name = "inviter_account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Inviter account ID cannot be null")
    @Schema(description = "Account ID of inviter")
    private UUID inviterAccountId;

    @Column(name = "invitee_email", nullable = false, length = 254)
    @Email(message = "Invalid email format")
    @NotBlank(message = "Invitee email cannot be blank")
    @Schema(description = "Email of invitee")
    private String inviteeEmail;

    @Column(name = "invitee_account_id", columnDefinition = "uuid")
    @Schema(description = "Account ID of invitee (if already registered)")
    private UUID inviteeAccountId;

    @Column(name = "token_hash", nullable = false, length = 512)
    @NotBlank(message = "Token hash cannot be blank")
    @Schema(description = "Hash of invitation token")
    private String tokenHash;

    @Column(nullable = false, length = 32)
    @Builder.Default
    @Schema(description = "Invitation status (PENDING, ACCEPTED, REJECTED, CANCELLED)")
    private String status = "PENDING";

    @Column(name = "expires_at", nullable = false, columnDefinition = "timestamp")
    @NotNull(message = "Expiry date cannot be null")
    @Schema(description = "Invitation expiration time")
    private LocalDateTime expiresAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;
}
