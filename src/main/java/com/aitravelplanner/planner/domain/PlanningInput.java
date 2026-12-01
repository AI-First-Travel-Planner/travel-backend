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
 */
public record PlanningInput(UUID tripId, List<Destination> destinations, LocalDate startDate, LocalDate endDate,
                            String timezone, long budgetVnd, LocalTime departureTime, LocalTime returnTime,
                            Instant createdAt, LocalDateTime createdAtLocal, int travelerCountUsed,
                            boolean isTravelerCountAssumed, List<Interest> interests, boolean usePopularPlaces,
                            TransportMode transportMode) {

    public PlanningInput {
        Objects.requireNonNull(tripId, "tripId");
        destinations = List.copyOf(destinations);
        Objects.requireNonNull(startDate, "startDate");
        Objects.requireNonNull(endDate, "endDate");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(createdAtLocal, "createdAtLocal");
        interests = List.copyOf(interests);
        if (destinations.isEmpty() || endDate.isBefore(startDate) || travelerCountUsed < 1) {
            throw new IllegalArgumentException("invalid planning input");
        }
    }

    public int calendarDays() {
        return (int) ChronoUnit.DAYS.between(startDate, endDate) + 1;
    }

    public List<UUID> destinationIds() {
        return destinations.stream().map(Destination::id).toList();
    }

    public TripFrame toFrame() {
        return new TripFrame(startDate, calendarDays(), destinationIds(), departureTime, returnTime, createdAtLocal);
    }

    public record Destination(UUID id, String name, int order) {
    }

    @Override
    public String toString() {
        return "PlanningInput[tripId=" + tripId + "]";
    }
}
