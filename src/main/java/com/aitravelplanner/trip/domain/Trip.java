package com.aitravelplanner.trip.domain;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Chuyến đi đã lưu ({@code trip-api.md} §3.4). Ngày/giờ là giờ địa phương kèm {@code timezone}; thời điểm là UTC.
 * {@code hasItinerary}/{@code planning} chưa có ở đây — lấy từ module itinerary/planner khi các module đó có.
 */
public record Trip(UUID id, UUID accountId, int version, List<Stop> destinations, LocalDate startDate,
                   LocalDate endDate, String timezone, long budgetVnd, LocalTime departureTime,
                   LocalTime returnTime, Integer travelerCount, List<Interest> interests,
                   TransportMode preferredTransport, TransportMode intercityTransport, boolean itineraryMismatch,
                   List<String> itineraryMismatchReasons, Instant createdAt, Instant updatedAt,
                   Long spendingBudgetVnd) {

    /** Chưa đặt ngân sách chi tiêu (trước TASK-219). */
    public Trip(UUID id, UUID accountId, int version, List<Stop> destinations, LocalDate startDate,
                LocalDate endDate, String timezone, long budgetVnd, LocalTime departureTime, LocalTime returnTime,
                Integer travelerCount, List<Interest> interests, TransportMode preferredTransport,
                TransportMode intercityTransport, boolean itineraryMismatch, List<String> itineraryMismatchReasons,
                Instant createdAt, Instant updatedAt) {
        this(id, accountId, version, destinations, startDate, endDate, timezone, budgetVnd, departureTime,
                returnTime, travelerCount, interests, preferredTransport, intercityTransport, itineraryMismatch,
                itineraryMismatchReasons, createdAt, updatedAt, null);
    }

    /** Chưa có phương tiện liên tỉnh (trước TASK-035). */
    public Trip(UUID id, UUID accountId, int version, List<Stop> destinations, LocalDate startDate,
                LocalDate endDate, String timezone, long budgetVnd, LocalTime departureTime, LocalTime returnTime,
                Integer travelerCount, List<Interest> interests, TransportMode preferredTransport,
                boolean itineraryMismatch, List<String> itineraryMismatchReasons, Instant createdAt,
                Instant updatedAt) {
        this(id, accountId, version, destinations, startDate, endDate, timezone, budgetVnd, departureTime,
                returnTime, travelerCount, interests, preferredTransport, null, itineraryMismatch,
                itineraryMismatchReasons, createdAt, updatedAt);
    }

    public int calendarDays() {
        return calendarDays(startDate, endDate);
    }

    /** Số ngày lịch tính cả ngày đi và ngày về (BRULE-ATP-03). */
    public static int calendarDays(LocalDate start, LocalDate end) {
        return (int) ChronoUnit.DAYS.between(start, end) + 1;
    }

    /** Một điểm đến của chuyến đi theo thứ tự người dùng, {@code order} bắt đầu từ 1. */
    public record Stop(UUID destinationId, String name, int order) {
    }

    /** Thông tin chuyến đi đã qua bộ kiểm, chưa lưu ({@code TripInput} §3.2 ở dạng có kiểu). */
    public record Draft(List<UUID> destinationIds, LocalDate startDate, LocalDate endDate, long budgetVnd,
                        LocalTime departureTime, LocalTime returnTime, Integer travelerCount,
                        List<Interest> interests, TransportMode preferredTransport,
                        TransportMode intercityTransport) {

        /** Chưa có phương tiện liên tỉnh (trước TASK-035). */
        public Draft(List<UUID> destinationIds, LocalDate startDate, LocalDate endDate, long budgetVnd,
                     LocalTime departureTime, LocalTime returnTime, Integer travelerCount,
                     List<Interest> interests, TransportMode preferredTransport) {
            this(destinationIds, startDate, endDate, budgetVnd, departureTime, returnTime, travelerCount, interests,
                    preferredTransport, null);
        }

        public int calendarDays() {
            return Trip.calendarDays(startDate, endDate);
        }

        @Override
        public String toString() {
            return "Trip.Draft[]";
        }
    }

    @Override
    public String toString() {
        return "Trip[id=" + id + "]";
    }
}
