package com.aitravelplanner.planner.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Đầu vào lập lịch (FR-BE-20, TASK-011): chuyến đi + hồ sơ du lịch đã lấy giá trị hiệu lực ({@code trip-api.md} §3.3).
 *
 * @param destinations   theo thứ tự chuyến đi
 * @param createdAt      thời điểm tạo (UTC) — dùng cho {@code CostEstimate.calculatedAt}
 * @param createdAtLocal thời điểm tạo theo giờ địa phương của chuyến đi — dùng cho khung giờ ngày 1
 * @param transportMode  phương tiện hiệu lực, {@code null} khi chuyến đi và hồ sơ đều trống
 * @param retained       hoạt động giữ lại khi tạo lại (TASK-023), rỗng khi tạo lần đầu
 * @param intercityTransport phương tiện liên tỉnh của chuyến đi, {@code null} khi chưa chọn (TASK-036 FR-T036-1)
 */
public record PlanningInput(UUID tripId, List<Destination> destinations, LocalDate startDate, LocalDate endDate,
                            String timezone, long budgetVnd, LocalTime departureTime, LocalTime returnTime,
                            Instant createdAt, LocalDateTime createdAtLocal, int travelerCountUsed,
                            boolean isTravelerCountAssumed, List<Interest> interests, boolean usePopularPlaces,
                            TransportMode transportMode, List<RetainedActivity> retained,
                            TransportMode intercityTransport) {

    public PlanningInput {
        Objects.requireNonNull(tripId, "tripId");
        destinations = List.copyOf(destinations);
        Objects.requireNonNull(startDate, "startDate");
        Objects.requireNonNull(endDate, "endDate");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(createdAtLocal, "createdAtLocal");
        interests = List.copyOf(interests);
        retained = List.copyOf(retained == null ? List.of() : retained);
        if (destinations.isEmpty() || endDate.isBefore(startDate) || travelerCountUsed < 1) {
            throw new IllegalArgumentException("invalid planning input");
        }
    }

    /** Chưa có phương tiện liên tỉnh (trước TASK-036). */
    public PlanningInput(UUID tripId, List<Destination> destinations, LocalDate startDate, LocalDate endDate,
                         String timezone, long budgetVnd, LocalTime departureTime, LocalTime returnTime,
                         Instant createdAt, LocalDateTime createdAtLocal, int travelerCountUsed,
                         boolean isTravelerCountAssumed, List<Interest> interests, boolean usePopularPlaces,
                         TransportMode transportMode, List<RetainedActivity> retained) {
        this(tripId, destinations, startDate, endDate, timezone, budgetVnd, departureTime, returnTime, createdAt,
                createdAtLocal, travelerCountUsed, isTravelerCountAssumed, interests, usePopularPlaces, transportMode,
                retained, null);
    }

    /** Đầu vào lần tạo đầu: không có hoạt động giữ lại. */
    public PlanningInput(UUID tripId, List<Destination> destinations, LocalDate startDate, LocalDate endDate,
                         String timezone, long budgetVnd, LocalTime departureTime, LocalTime returnTime,
                         Instant createdAt, LocalDateTime createdAtLocal, int travelerCountUsed,
                         boolean isTravelerCountAssumed, List<Interest> interests, boolean usePopularPlaces,
                         TransportMode transportMode) {
        this(tripId, destinations, startDate, endDate, timezone, budgetVnd, departureTime, returnTime, createdAt,
                createdAtLocal, travelerCountUsed, isTravelerCountAssumed, interests, usePopularPlaces, transportMode,
                List.of());
    }

    public PlanningInput withRetained(List<RetainedActivity> activities) {
        return new PlanningInput(tripId, destinations, startDate, endDate, timezone, budgetVnd, departureTime,
                returnTime, createdAt, createdAtLocal, travelerCountUsed, isTravelerCountAssumed, interests,
                usePopularPlaces, transportMode, activities, intercityTransport);
    }

    public int calendarDays() {
        return (int) ChronoUnit.DAYS.between(startDate, endDate) + 1;
    }

    public List<UUID> destinationIds() {
        return destinations.stream().map(Destination::id).toList();
    }

    public TripFrame toFrame() {
        return toFrame(false);
    }

    /** @param wideDay khung ngày 07:00–22:00 (TASK-162) */
    public TripFrame toFrame(boolean wideDay) {
        return new TripFrame(startDate, calendarDays(), destinationIds(), departureTime, returnTime, createdAtLocal,
                wideDay);
    }

    public record Destination(UUID id, String name, int order) {
    }

    @Override
    public String toString() {
        return "PlanningInput[tripId=" + tripId + "]";
    }
}
