package com.aitravelplanner.itinerary.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/** Bảng {@code itinerary_leg} (V8, TASK-016). Giá trị {@code null} = chưa xác định (thiếu khác 0). */
@Entity
@Table(name = "itinerary_leg")
public class ItineraryLegEntity implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "day_id", nullable = false)
    private UUID dayId;

    @Column(nullable = false)
    private String scope;

    @Column(name = "from_activity_id")
    private UUID fromActivityId;

    @Column(name = "to_activity_id")
    private UUID toActivityId;

    @Column(name = "from_destination_id", nullable = false)
    private UUID fromDestinationId;

    @Column(name = "to_destination_id", nullable = false)
    private UUID toDestinationId;

    @Column(name = "transport_mode")
    private String transportMode;

    @Column(name = "duration_minutes")
    private Integer durationMinutes;

    @Column(name = "distance_meters")
    private Integer distanceMeters;

    @Column(name = "cost_vnd")
    private Long costVnd;

    @Column(nullable = false)
    private String source;

    @Column(name = "is_estimate", nullable = false)
    private boolean estimate;

    @Column(name = "source_updated_at")
    private Instant sourceUpdatedAt;

    @Column(name = "route_status", nullable = false)
    private String routeStatus;

    /** Đường vẽ {@code polyline5} cùng kết quả tuyến với phút, mét (V14, TASK-032); {@code null} khi không có. */
    @Column(name = "encoded_polyline")
    private String encodedPolyline;

    @Transient
    private boolean isNew;

    protected ItineraryLegEntity() {
    }

    /** Giá trị một chặng theo field {@code Leg} §3.6, kèm đường vẽ cho bản đồ ({@code route-api.md} §2.1). */
    public record Values(UUID id, String scope, UUID fromActivityId, UUID toActivityId, UUID fromDestinationId,
                         UUID toDestinationId, String transportMode, Integer durationMinutes, Integer distanceMeters,
                         Long costVnd, String source, boolean estimate, Instant sourceUpdatedAt,
                         String routeStatus, String encodedPolyline) {
    }

    public static ItineraryLegEntity of(UUID dayId, Values v) {
        ItineraryLegEntity e = new ItineraryLegEntity();
        e.id = v.id();
        e.dayId = dayId;
        e.scope = v.scope();
        e.fromActivityId = v.fromActivityId();
        e.toActivityId = v.toActivityId();
        e.fromDestinationId = v.fromDestinationId();
        e.toDestinationId = v.toDestinationId();
        e.transportMode = v.transportMode();
        e.durationMinutes = v.durationMinutes();
        e.distanceMeters = v.distanceMeters();
        e.costVnd = v.costVnd();
        e.source = v.source();
        e.estimate = v.estimate();
        e.sourceUpdatedAt = v.sourceUpdatedAt();
        e.routeStatus = v.routeStatus();
        e.encodedPolyline = v.encodedPolyline();
        e.isNew = true;
        return e;
    }

    public UUID getDayId() {
        return dayId;
    }

    public Values values() {
        return new Values(id, scope, fromActivityId, toActivityId, fromDestinationId, toDestinationId, transportMode,
                durationMinutes, distanceMeters, costVnd, source, estimate, sourceUpdatedAt, routeStatus,
                encodedPolyline);
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }
}
