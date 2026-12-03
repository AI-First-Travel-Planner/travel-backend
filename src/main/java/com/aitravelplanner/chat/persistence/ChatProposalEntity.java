package com.aitravelplanner.chat.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Chat proposal entity
 */
@Entity
@Table(name = "chat_proposal")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Proposal in chat")
public class ChatProposalEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "conversation_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Conversation ID cannot be null")
    @Schema(description = "Associated conversation ID")
    private UUID conversationId;

    @Column(name = "proposal_type", nullable = false, length = 50)
    @NotBlank(message = "Proposal type cannot be blank")
    @Schema(description = "Proposal type (ITINERARY, PLACE, ACTIVITY, SCHEDULE)")
    private String proposalType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "proposal_data", columnDefinition = "jsonb", nullable = false)
    @Schema(description = "Proposal data as JSON")
    private String proposalData;

    @Column(nullable = false, length = 32)
    @Builder.Default
    @Schema(description = "Proposal status (PENDING, ACCEPTED, REJECTED, MODIFIED)")
    private String status = "PENDING";

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;
}