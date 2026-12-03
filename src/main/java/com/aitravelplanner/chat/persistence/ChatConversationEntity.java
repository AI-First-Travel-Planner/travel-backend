package com.aitravelplanner.chat.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Chat conversation entity
 */
@Entity
@Table(name = "chat_conversation")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Chat conversation")
public class ChatConversationEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "trip_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Trip ID cannot be null")
    @Schema(description = "Associated trip ID")
    private UUID tripId;

    @Column(name = "initiated_by_account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Initiator account ID cannot be null")
    @Schema(description = "Account ID who initiated conversation")
    private UUID initiatedByAccountId;

    @Column(name = "latest_message", columnDefinition = "TEXT")
    @Schema(description = "Latest message text")
    private String latestMessage;

    @Column(name = "latest_message_at", columnDefinition = "timestamp")
    @Schema(description = "Timestamp of latest message")
    private LocalDateTime latestMessageAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;
}