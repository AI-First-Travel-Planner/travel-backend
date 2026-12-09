package com.aitravelplanner.routing.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Dữ liệu bản đồ của lịch trình đã lưu ({@code route-api.md} v0.1 §3.1, TASK-032 FR-T032-4). {@code lat}, {@code lng}
 * của {@link Point} luôn có; địa điểm thiếu toạ độ nằm ở {@link Unlocatable}.
 */
public record ItineraryMap(UUID tripId, int itineraryVersion, String polylineEncoding, List<Day> days) {

    public static final String POLYLINE5 = "polyline5";

    public record Day(LocalDate date, List<Point> points, List<Unlocatable> unlocatable, List<Segment> segments) {
    }

    public record Point(int order, UUID activityId, UUID placeId, String name, String type, BigDecimal lat,
                        BigDecimal lng) {
    }

    public record Unlocatable(int order, UUID activityId, UUID placeId, String name, String type) {
    }

    public record Segment(UUID legId, UUID fromActivityId, UUID toActivityId, String status, String encodedPolyline) {
    }
}
