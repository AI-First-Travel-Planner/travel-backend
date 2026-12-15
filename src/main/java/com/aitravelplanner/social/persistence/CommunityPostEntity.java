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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Community post entity
 */
@Entity
@Table(name = "community_post")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Community post")
public class CommunityPostEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Account ID cannot be null")
    @Schema(description = "Author account ID")
    private UUID accountId;

    @Column(nullable = false, length = 500)
    @NotBlank(message = "Title cannot be blank")
    @Schema(description = "Post title")
    private String title;

    @Column(columnDefinition = "TEXT", nullable = false)
    @NotBlank(message = "Content cannot be blank")
    @Schema(description = "Post content")
    private String content;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "media_urls", columnDefinition = "jsonb")
    @Schema(description = "Media URLs as JSON array")
    private String mediaUrls;

    @Column(name = "is_public", nullable = false)
    @Builder.Default
    @Schema(description = "Whether post is public")
    private boolean isPublic = true;

    /** Lịch trình được chia sẻ trong bài (null = bài thường). Bài công khai + chuyến công khai ⇒ API-15/32 dùng được. */
    @Column(name = "itinerary_id", columnDefinition = "uuid")
    @Schema(description = "Shared itinerary ID")
    private UUID itineraryId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Last update timestamp")
    private LocalDateTime updatedAt;
}
