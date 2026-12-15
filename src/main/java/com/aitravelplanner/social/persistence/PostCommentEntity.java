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
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Post comment entity
 */
@Entity
@Table(name = "post_comment")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Comment on a post")
public class PostCommentEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "post_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Post ID cannot be null")
    @Schema(description = "Associated post ID")
    private UUID postId;

    @Column(name = "account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Account ID cannot be null")
    @Schema(description = "Author account ID")
    private UUID accountId;

    @Column(name = "parent_comment_id", columnDefinition = "uuid")
    @Schema(description = "Parent comment ID for nested replies")
    private UUID parentCommentId;

    @Column(columnDefinition = "TEXT", nullable = false)
    @NotBlank(message = "Content cannot be blank")
    @Schema(description = "Comment content")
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
