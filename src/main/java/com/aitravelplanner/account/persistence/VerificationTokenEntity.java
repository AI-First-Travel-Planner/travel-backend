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
 * Verification token entity for email verification and password reset
 */
@Entity
@Table(name = "verification_token")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Verification token for email and password operations")
public class VerificationTokenEntity {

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
    @Schema(description = "Hash of the verification token")
    private String tokenHash;

    @Column(nullable = false, length = 32)
    @NotBlank(message = "Token type cannot be blank")
    @Schema(description = "Type of verification (EMAIL_VERIFICATION, PASSWORD_RESET, EMAIL_CHANGE)")
    private String type;

    @Column(name = "expires_at", nullable = false, columnDefinition = "timestamp")
    @NotNull(message = "Expiry date cannot be null")
    @Schema(description = "Token expiration time")
    private LocalDateTime expiresAt;

    @Column(name = "used_at", columnDefinition = "timestamp")
    @Schema(description = "When token was used")
    private LocalDateTime usedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;
}
