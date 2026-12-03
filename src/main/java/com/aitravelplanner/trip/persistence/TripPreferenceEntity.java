package com.aitravelplanner.trip.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.Min;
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
 * Trip preference entity
 */
@Entity
@Table(name = "trip_preference")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Preferences for a trip")
public class TripPreferenceEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "trip_id", columnDefinition = "uuid", nullable = false, unique = true)
    @NotNull(message = "Trip ID cannot be null")
    @Schema(description = "Associated trip ID")
    private UUID tripId;

    @Column(name = "departure_time", length = 10)
    @Schema(description = "Preferred departure time")
    private String departureTime;

    @Column(name = "return_time", length = 10)
    @Schema(description = "Preferred return time")
    private String returnTime;

    @Column(name = "num_people")
    @Min(value = 1, message = "Number of people must be at least 1")
    @Schema(description = "Number of people on trip")
    private Integer numPeople;

    @Column(name = "travel_style", length = 100)
    @Schema(description = "Travel style preference")
    private String travelStyle;

    @Column(name = "preferred_transportation", length = 255)
    @Schema(description = "Preferred transportation mode")
    private String preferredTransportation;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "interests", columnDefinition = "jsonb")
    @Schema(description = "Trip interests as JSON")
    private String interests;

    /** Số phòng người dùng nhập (journal 2026-11-04-trip-budget-breakdown); {@code null} = chưa nhập. */
    @Column(name = "room_count")
    private Integer roomCount;

    /** VND mỗi phòng mỗi đêm người dùng nhập; {@code null} = chưa nhập. */
    @Column(name = "room_price_per_night")
    private Long roomPricePerNight;

    /** VND vé đi–về cả nhóm người dùng nhập; {@code null} = chưa nhập. */
    @Column(name = "intercity_transport_cost")
    private Long intercityTransportCost;

    /** VND đi lại tại chỗ cả chuyến người dùng nhập; {@code null} = chưa nhập. */
    @Column(name = "local_transport_cost")
    private Long localTransportCost;

    /** {@code ready_at_destination} (null tính như vậy, đúng AC-F14.7) | {@code leave_origin}. */
    @Column(name = "departure_time_type", length = 32)
    private String departureTimeType;

    /** {@code depart_last_place} (null tính như vậy, đúng AC-F14.7) | {@code arrive_end_point}. */
    @Column(name = "return_time_type", length = 32)
    private String returnTimeType;

    /** Giờ đến dự kiến "HH:mm" người dùng nhập (vd theo vé); {@code null} = chưa biết. */
    @Column(name = "expected_arrival_time", length = 10)
    private String expectedArrivalTime;

    /** {@code at_destination} | {@code manual}. Không có toạ độ: GPS không được lưu. */
    @Column(name = "origin_mode", length = 32)
    private String originMode;

    @Column(name = "origin_name", length = 255)
    private String originName;

    /** {@code same_as_origin} | {@code other}. */
    @Column(name = "end_location_mode", length = 32)
    private String endLocationMode;

    @Column(name = "end_location_name", length = 255)
    private String endLocationName;

    /** {@code no_overnight} | {@code free_stay} | {@code booked} | {@code need_recommendation}. */
    @Column(name = "accommodation_mode", length = 32)
    private String accommodationMode;

    @Column(name = "special_request", columnDefinition = "TEXT")
    @Schema(description = "Special requests for trip")
    private String specialRequest;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Last update timestamp")
    private LocalDateTime updatedAt;
}
