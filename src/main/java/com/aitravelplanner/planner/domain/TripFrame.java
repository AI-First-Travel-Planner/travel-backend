package com.aitravelplanner.planner.domain;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Khung chuyến đi dùng chung cho bộ xếp giờ và bộ kiểm (TASK-009). Mọi giờ là giờ địa phương của điểm đến
 * (BRULE-ATP-04); "bây giờ" là {@code createdAtLocal} truyền vào, không đọc đồng hồ.
 *
 * @param destinationIds điểm đến theo thứ tự của chuyến đi
 * @param departureTime  giờ đi, {@code null} nếu không có
 * @param returnTime     giờ về, {@code null} nếu không có
 * @param createdAtLocal thời điểm tạo phương án, giờ địa phương
 */
public record TripFrame(LocalDate startDate, int calendarDays, List<UUID> destinationIds, LocalTime departureTime,
                        LocalTime returnTime, LocalDateTime createdAtLocal) {

    public static final LocalTime DAY_START = LocalTime.of(8, 0);
    public static final LocalTime DAY_END = LocalTime.of(21, 0);
    /** Tạo sau mốc này (ngày đi là hôm nay, không có giờ đi) ⇒ ngày 1 không có giờ (AC-BE-23.3). */
    public static final LocalTime LATE_CREATION = LocalTime.of(20, 0);
    /** Khung giờ còn lại dưới mốc này do giờ đi/giờ về ⇒ ngày được miễn ≥1 hoạt động (AC-BE-24.4). */
    public static final Duration SHORT_WINDOW = Duration.ofHours(2);

    public TripFrame {
        Objects.requireNonNull(startDate, "startDate");
        Objects.requireNonNull(createdAtLocal, "createdAtLocal");
        if (calendarDays < 1) {
            throw new IllegalArgumentException("calendarDays must be >= 1");
        }
        destinationIds = List.copyOf(Objects.requireNonNull(destinationIds, "destinationIds"));
        if (destinationIds.isEmpty()) {
            throw new IllegalArgumentException("destinationIds must not be empty");
        }
    }

    /** {@code dayIndex} 1 = ngày đi. */
    public LocalDate dateOf(int dayIndex) {
        return startDate.plusDays(dayIndex - 1L);
    }

    public boolean isLastDay(int dayIndex) {
        return dayIndex == calendarDays;
    }

    private boolean startsTodayWithoutDeparture(int dayIndex) {
        return dayIndex == 1 && departureTime == null && startDate.equals(createdAtLocal.toLocalDate());
    }

    /** Ngày 1 là hôm nay, không có giờ đi, tạo sau 20:00 ⇒ ngày 1 không có hoạt động có giờ. */
    public boolean isLateCreationDay(int dayIndex) {
        return startsTodayWithoutDeparture(dayIndex) && createdAtLocal.toLocalTime().isAfter(LATE_CREATION);
    }

    /** Khung giờ được xếp của ngày; rỗng khi ngày không còn giờ nào (AC-BE-23.1 → 23.3). */
    public Optional<DayWindow> windowOf(int dayIndex) {
        if (isLateCreationDay(dayIndex)) {
            return Optional.empty();
        }
        LocalTime start = DAY_START;
        LocalTime end = DAY_END;
        if (dayIndex == 1 && departureTime != null && departureTime.isAfter(start)) {
            start = departureTime;
        }
        if (startsTodayWithoutDeparture(dayIndex)) {
            LocalTime rounded = roundUpToHalfHour(createdAtLocal.toLocalTime());
            if (rounded == null) {
                return Optional.empty();
            }
            if (rounded.isAfter(start)) {
                start = rounded;
            }
        }
        if (isLastDay(dayIndex) && returnTime != null && returnTime.isBefore(end)) {
            end = returnTime;
        }
        return start.isBefore(end) ? Optional.of(new DayWindow(start, end)) : Optional.empty();
    }

    /** Khung giờ còn lại dưới 2 giờ (hoặc không còn) do giờ đi hoặc giờ về (AC-BE-24.4, BRULE-ATP-45). */
    public boolean isShortWindowDueToDepartureOrReturn(int dayIndex) {
        boolean byDeparture = dayIndex == 1 && departureTime != null;
        boolean byReturn = isLastDay(dayIndex) && returnTime != null;
        if (!byDeparture && !byReturn) {
            return false;
        }
        return windowOf(dayIndex).map(w -> w.length().compareTo(SHORT_WINDOW) < 0).orElse(true);
    }

    /** Làm tròn lên mốc 30 phút; {@code null} khi vượt qua nửa đêm. */
    static LocalTime roundUpToHalfHour(LocalTime time) {
        int seconds = time.toSecondOfDay();
        int rounded = ((seconds + 1799) / 1800) * 1800;
        return rounded >= 24 * 3600 ? null : LocalTime.ofSecondOfDay(rounded);
    }

    public record DayWindow(LocalTime start, LocalTime end) {

        public Duration length() {
            return Duration.between(start, end);
        }

        public boolean contains(LocalTime from, LocalTime to) {
            return !from.isBefore(start) && !to.isAfter(end);
        }
    }
}
