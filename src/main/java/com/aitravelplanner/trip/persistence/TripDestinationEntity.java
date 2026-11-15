package com.aitravelplanner.trip.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.UUID;

/**
 * Một dòng của bảng {@code trip_destination} (V5): điểm đến thứ {@code position} (1..5) của chuyến đi.
 * Khoá chính {@code (trip_id, position)}; {@link TripEntity} giữ danh sách theo {@code position}.
 */
@Embeddable
public class TripDestinationEntity {

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "position", nullable = false)
    private Integer position;

    @Column(name = "destination_id", nullable = false, columnDefinition = "uuid")
    private UUID destinationId;

    protected TripDestinationEntity() {
    }

    public TripDestinationEntity(int position, UUID destinationId) {
        this.position = position;
        this.destinationId = destinationId;
    }

    public int position() {
        return position;
    }

    public UUID destinationId() {
        return destinationId;
    }
}
