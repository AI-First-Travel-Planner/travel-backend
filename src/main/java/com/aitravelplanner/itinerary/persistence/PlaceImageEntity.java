package com.aitravelplanner.itinerary.persistence;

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
 * Place image entity
 */
@Entity
@Table(name = "place_image")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Image for a place")
public class PlaceImageEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "place_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Place ID cannot be null")
    @Schema(description = "Associated place ID")
    private UUID placeId;

    @Column(name = "image_url", nullable = false, length = 1024)
    @NotBlank(message = "Image URL cannot be blank")
    @Schema(description = "URL to the image")
    private String imageUrl;

    @Column(name = "source", length = 100)
    @Schema(description = "Source of the image")
    private String source;

    /** Trang mô tả ảnh (Commons) — liên kết ghi nguồn. */
    @Column(name = "source_url", length = 1024)
    private String sourceUrl;

    @Column(name = "author", length = 500)
    private String author;

    @Column(name = "license", length = 100)
    private String license;

    @Column(name = "license_url", length = 500)
    private String licenseUrl;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;
}
