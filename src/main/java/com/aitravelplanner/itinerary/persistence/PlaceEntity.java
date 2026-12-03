package com.aitravelplanner.itinerary.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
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

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Place entity
 */
@Entity
@Table(name = "place")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Place/venue for activities")
public class PlaceEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "destination_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Destination ID cannot be null")
    @Schema(description = "Destination ID")
    private UUID destinationId;

    @Column(name = "google_place_id", length = 255)
    @Schema(description = "Google Places API ID")
    private String googlePlaceId;

    @Column(nullable = false, length = 255)
    @NotBlank(message = "Name cannot be blank")
    @Schema(description = "Place name")
    private String name;

    @Column(nullable = false, length = 50)
    @NotBlank(message = "Type cannot be blank")
    @Schema(description = "Place type (RESTAURANT, ATTRACTION, ACCOMMODATION, TRANSPORT, ACTIVITY, OTHER)")
    private String type;

    @Column(columnDefinition = "TEXT")
    @Schema(description = "Place address")
    private String address;

    @Column(nullable = false)
    @NotNull(message = "Latitude cannot be null")
    @DecimalMin(value = "-90.0", message = "Latitude must be between -90 and 90")
    @DecimalMax(value = "90.0", message = "Latitude must be between -90 and 90")
    @Schema(description = "Latitude coordinate")
    private BigDecimal latitude;

    @Column(nullable = false)
    @NotNull(message = "Longitude cannot be null")
    @DecimalMin(value = "-180.0", message = "Longitude must be between -180 and 180")
    @DecimalMax(value = "180.0", message = "Longitude must be between -180 and 180")
    @Schema(description = "Longitude coordinate")
    private BigDecimal longitude;

    @Column(name = "rating")
    @DecimalMin(value = "0.0", message = "Rating must be at least 0")
    @DecimalMax(value = "5.0", message = "Rating must be at most 5")
    @Schema(description = "Place rating")
    private BigDecimal rating;

    @Column(name = "avg_visit_minutes")
    @Min(value = 0, message = "Average visit minutes must be positive")
    @Schema(description = "Average visit duration in minutes")
    private Integer avgVisitMinutes;

    /** Chỉ {@code VERIFIED} được xếp giờ; {@code TEST_SEED} chỉ dùng cho dev/test (AC-F19, journal 2026-11-07). */
    @Column(name = "visit_duration_status", nullable = false, length = 16)
    @Builder.Default
    private String visitDurationStatus = "UNKNOWN";

    /** {@code official_tourism} | {@code venue_website} | {@code admin_verified} | {@code test_seed}. */
    @Column(name = "visit_duration_source_type", length = 32)
    private String visitDurationSourceType;

    @Column(name = "visit_duration_source_url", length = 1024)
    private String visitDurationSourceUrl;

    @Column(name = "visit_duration_verified_at", columnDefinition = "timestamp")
    private LocalDateTime visitDurationVerifiedAt;

    @Column(name = "visit_duration_verified_by", length = 100)
    private String visitDurationVerifiedBy;

    @Column(name = "estimated_cost")
    @Min(value = 0, message = "Cost must be positive")
    @Schema(description = "Estimated cost in VND")
    private Long estimatedCost;

    /** {@code per_person} | {@code per_group} | {@code per_vehicle} | {@code per_room_night}; {@code null} = theo người. */
    @Column(name = "price_unit", length = 20)
    private String priceUnit;

    @Column(name = "price_source", length = 100)
    @Schema(description = "Source of price information")
    private String priceSource;

    @Column(name = "price_updated_at", columnDefinition = "timestamp")
    @Schema(description = "Last price update")
    private LocalDateTime priceUpdatedAt;

    @Column(name = "provider_url", length = 1024)
    @Schema(description = "URL to provider's website")
    private String providerUrl;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "opening_hours", columnDefinition = "jsonb")
    @Schema(description = "Opening hours as JSON")
    private String openingHours;

    @Column(nullable = false, length = 32)
    @Builder.Default
    @Schema(description = "Place status (ACTIVE, INACTIVE, CLOSED)")
    private String status = "ACTIVE";

    /** Nguồn của dòng: {@code seed} · {@code osm} · {@code mock}; {@code null} = nhập tay/không rõ. */
    @Column(name = "data_source", length = 32)
    private String dataSource;

    /** Khoá trong nguồn (OSM {@code node/123}); duy nhất theo điểm đến + nguồn. */
    @Column(name = "source_ref", length = 255)
    private String sourceRef;

    /** Nhóm chi tiết snake_case (museum, park, cafe…) để khớp sở thích; {@code null} = chưa phân nhóm. */
    @Column(length = 50)
    private String category;

    /** Độ nổi bật lúc nạp từ nguồn (Wikidata, Wikipedia, giờ mở cửa, website); {@code null} = chưa tính. */
    @Column(name = "notability")
    private Integer notability;

    @Column(name = "suggested_by", columnDefinition = "uuid")
    @Schema(description = "Suggested by account ID")
    private UUID suggestedBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Last update timestamp")
    private LocalDateTime updatedAt;
}
