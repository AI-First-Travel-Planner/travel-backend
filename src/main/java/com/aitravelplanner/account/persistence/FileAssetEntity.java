package com.aitravelplanner.account.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.Min;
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
 * File asset entity for storing user uploads
 */
@Entity
@Table(name = "file_asset")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "File asset stored for users")
public class FileAssetEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "owner_account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Owner account ID cannot be null")
    @Schema(description = "Account ID of the file owner")
    private UUID ownerAccountId;

    @Column(name = "object_key", nullable = false, length = 512)
    @NotBlank(message = "Object key cannot be blank")
    @Schema(description = "Storage object key/path")
    private String objectKey;

    @Column(name = "url", nullable = false, length = 1024)
    @NotBlank(message = "URL cannot be blank")
    @Schema(description = "Public URL to access the file")
    private String url;

    @Column(name = "content_type", nullable = false, length = 100)
    @NotBlank(message = "Content type cannot be blank")
    @Schema(description = "MIME type of the file")
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    @Min(value = 0, message = "Size must be positive")
    @Schema(description = "File size in bytes")
    private Long sizeBytes;

    @Column(name = "purpose", length = 50)
    @Schema(description = "Purpose of the file (AVATAR, RECEIPT, PHOTO, etc.)")
    private String purpose;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;
}
