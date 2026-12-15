package com.aitravelplanner.social.persistence;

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
 * Vote entity
 */
@Entity
@Table(name = "vote")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Vote on resource")
public class VoteEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "resource_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Resource ID cannot be null")
    @Schema(description = "Resource being voted on")
    private UUID resourceId;

    @Column(name = "resource_type", nullable = false, length = 50)
    @NotBlank(message = "Resource type cannot be blank")
    @Schema(description = "Type of resource (PLACE, REVIEW, COMMENT, POST)")
    private String resourceType;

    @Column(name = "account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Account ID cannot be null")
    @Schema(description = "Account ID of voter")
    private UUID accountId;

    @Column(name = "vote_type", nullable = false, length = 32)
    @NotBlank(message = "Vote type cannot be blank")
    @Schema(description = "Vote type (UPVOTE, DOWNVOTE)")
    private String voteType;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;
}
