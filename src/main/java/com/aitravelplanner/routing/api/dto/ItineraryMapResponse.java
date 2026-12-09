package com.aitravelplanner.routing.api.dto;

import com.aitravelplanner.routing.application.ItineraryMap;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** {@code ItineraryMap} ({@code route-api.md} v0.1 §3.1). */
public record ItineraryMapResponse(UUID tripId, int itineraryVersion, String polylineEncoding, List<Day> days) {

    public record Day(LocalDate date, List<Point> points, List<Unlocatable> unlocatable, List<Segment> segments) {
    }

    public record Point(int order, UUID activityId, UUID placeId, String name, String type, Coordinates coordinates) {
    }

    public record Unlocatable(int order, UUID activityId, UUID placeId, String name, String type) {
    }

    public record Coordinates(BigDecimal lat, BigDecimal lng) {
    }

    /** {@code encodedPolyline} luôn có mặt, {@code null} khi {@code unavailable}. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Segment(UUID legId, UUID fromActivityId, UUID toActivityId, String status, String encodedPolyline) {
    }

    public static ItineraryMapResponse from(ItineraryMap m) {
        return new ItineraryMapResponse(m.tripId(), m.itineraryVersion(), m.polylineEncoding(),
                m.days().stream().map(d -> new Day(d.date(),
                        d.points().stream().map(p -> new Point(p.order(), p.activityId(), p.placeId(), p.name(),
                                p.type(), new Coordinates(p.lat(), p.lng()))).toList(),
                        d.unlocatable().stream().map(u -> new Unlocatable(u.order(), u.activityId(), u.placeId(),
                                u.name(), u.type())).toList(),
                        d.segments().stream().map(s -> new Segment(s.legId(), s.fromActivityId(), s.toActivityId(),
                                s.status(), s.encodedPolyline())).toList())).toList());
    }
}
