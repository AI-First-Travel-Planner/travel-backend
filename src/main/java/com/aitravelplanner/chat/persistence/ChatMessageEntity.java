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

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Chat message entity
 */
@Entity
@Table(name = "chat_message")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Chat message")
public class ChatMessageEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "conversation_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Conversation ID cannot be null")
    @Schema(description = "Associated conversation ID")
    private UUID conversationId;

    @Column(name = "account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Account ID cannot be null")
    @Schema(description = "Account ID of message sender")
    private UUID accountId;

    @Column(name = "message_type", nullable = false, length = 32)
    @NotBlank(message = "Message type cannot be blank")
    @Schema(description = "Message type (TEXT, SYSTEM, PROPOSAL)")
    private String messageType;

    @Column(columnDefinition = "TEXT", nullable = false)
    @NotBlank(message = "Content cannot be blank")
    @Schema(description = "Message content")
    private String content;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;
}