package com.aitravelplanner.itinerary.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Bảng {@code itinerary_custom_place} (V44, TASK-170): nơi người dùng tự thêm. Tên, địa chỉ, toạ độ là dữ liệu riêng: không log,
 * {@link #toString} chỉ có id.
 */
@Entity
@Table(name = "itinerary_custom_place")
public class ItineraryCustomPlaceEntity {

    @Id
    private UUID id;

    @Column(name = "trip_id", nullable = false)
    private UUID tripId;

    @Column(name = "destination_id", nullable = false)
    private UUID destinationId;

    @Column(name = "origin", nullable = false)
    private String origin;

    @Column(name = "kind", nullable = false)
    private String kind;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "address")
    private String address;

    @Column(name = "lat")
    private Double lat;

    @Column(name = "lng")
    private Double lng;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ItineraryCustomPlaceEntity() {
    }

    /** Nơi mới thêm; {@code lat}, {@code lng} cùng {@code null} khi tự gõ tên. */
    public static ItineraryCustomPlaceEntity of(UUID id, UUID tripId, UUID destinationId, String origin, String kind,
                                                String name, String address, Double lat, Double lng, Instant now) {
        ItineraryCustomPlaceEntity e = new ItineraryCustomPlaceEntity();
        e.id = id;
        e.tripId = tripId;
        e.destinationId = destinationId;
        e.origin = origin;
        e.kind = kind;
        e.name = name;
        e.address = address;
        e.lat = lat;
        e.lng = lng;
        e.createdAt = now;
        return e;
    }

    /** Nơi này vừa sang ngày của điểm đến khác. */
    public void moveTo(UUID destinationId) {
        this.destinationId = destinationId;
    }

    public UUID getId() {
        return id;
    }

    public UUID getTripId() {
        return tripId;
    }

    public UUID getDestinationId() {
        return destinationId;
    }

    public String getOrigin() {
        return origin;
    }

    public String getKind() {
        return kind;
    }

    public String getName() {
        return name;
    }

    public String getAddress() {
        return address;
    }

    public Double getLat() {
        return lat;
    }

    public Double getLng() {
        return lng;
    }

    @Override
    public String toString() {
        return "ItineraryCustomPlaceEntity[id=" + id + "]";
    }
}
