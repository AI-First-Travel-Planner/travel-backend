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
 * @param wideDay        khung ngày 07:00–22:00, giờ đi chỉ cắt chuyến trong ngày (TASK-162); {@code false} ⇒ khung
 *                       08:00–21:00, giờ đi luôn cắt ngày 1
 */
public record TripFrame(LocalDate startDate, int calendarDays, List<UUID> destinationIds, LocalTime departureTime,
                        LocalTime returnTime, LocalDateTime createdAtLocal, boolean wideDay) {

    /** Giờ tham quan của mọi ngày, và khung ngày khi không bật {@link #wideDay}. */
    public static final LocalTime DAY_START = LocalTime.of(8, 0);
    public static final LocalTime DAY_END = LocalTime.of(21, 0);
    public static final LocalTime WIDE_DAY_START = LocalTime.of(7, 0);
    public static final LocalTime WIDE_DAY_END = LocalTime.of(22, 0);
    /** Tạo sau mốc này vào chính ngày đi ⇒ ngày 1 không có giờ (AC-BE-23.3). */
    public static final LocalTime LATE_CREATION = LocalTime.of(20, 0);
    public static final LocalTime WIDE_LATE_CREATION = LocalTime.of(21, 0);
    /** Giờ tham quan còn lại dưới mốc này ⇒ ngày được miễn ≥1 hoạt động (AC-BE-24.4). */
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

    /** Khung 08:00–21:00. */
    public TripFrame(LocalDate startDate, int calendarDays, List<UUID> destinationIds, LocalTime departureTime,
                     LocalTime returnTime, LocalDateTime createdAtLocal) {
        this(startDate, calendarDays, destinationIds, departureTime, returnTime, createdAtLocal, false);
    }

    /** {@code dayIndex} 1 = ngày đi. */
    public LocalDate dateOf(int dayIndex) {
        return startDate.plusDays(dayIndex - 1L);
    }

    public boolean isLastDay(int dayIndex) {
        return dayIndex == calendarDays;
    }

    /** Giờ đi cắt ngày này: ngày 1, và chỉ của chuyến trong ngày khi bật {@link #wideDay} (TASK-162 §6.1). */
    private boolean isCutByDeparture(int dayIndex) {
        return dayIndex == 1 && departureTime != null && (!wideDay || calendarDays == 1);
    }

    /** Ngày 1 là hôm nay và không theo giờ đi ⇒ bắt đầu từ giờ tạo. */
    private boolean startsAtCreation(int dayIndex) {
        return dayIndex == 1 && !isCutByDeparture(dayIndex) && startDate.equals(createdAtLocal.toLocalDate());
    }

    /** Ngày 1 bắt đầu từ giờ tạo mà tạo sau 20:00 (21:00 khi bật {@link #wideDay}) ⇒ không có hoạt động có giờ. */
    public boolean isLateCreationDay(int dayIndex) {
        return startsAtCreation(dayIndex)
                && createdAtLocal.toLocalTime().isAfter(wideDay ? WIDE_LATE_CREATION : LATE_CREATION);
    }

    /**
     * Giờ bắt đầu ngày 1 khi ngày 1 là hôm nay: giờ tạo làm tròn lên 30 phút, tạo quá muộn ⇒ cuối khung ngày.
     * {@code null} khi ngày 1 không theo giờ tạo. Dùng cho bữa ăn (TASK-162 §6.4).
     */
    public LocalTime firstDayStartToday() {
        if (!startsAtCreation(1)) {
            return null;
        }
        LocalTime rounded = roundUpToHalfHour(createdAtLocal.toLocalTime());
        return isLateCreationDay(1) || rounded == null ? dayEnd() : rounded;
    }

    private LocalTime dayStart() {
        return wideDay ? WIDE_DAY_START : DAY_START;
    }

    private LocalTime dayEnd() {
        return wideDay ? WIDE_DAY_END : DAY_END;
    }

    /** Khung giờ của ngày; rỗng khi ngày không còn giờ nào (AC-BE-23.1 → 23.3). */
    public Optional<DayWindow> windowOf(int dayIndex) {
        if (isLateCreationDay(dayIndex)) {
            return Optional.empty();
        }
        LocalTime start = dayStart();
        LocalTime end = dayEnd();
        if (isCutByDeparture(dayIndex) && departureTime.isAfter(start)) {
            start = departureTime;
        }
        if (startsAtCreation(dayIndex)) {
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

    /**
     * Phần khung ngày nằm trong giờ tham quan 08:00–21:00 (TASK-162 §6.2): bộ xếp giờ, bước lấp chỗ trống, bước thay nơi,
     * trần số nơi và khung gửi AI chỉ dùng phần này. Rỗng khi không còn phần nào.
     */
    public Optional<DayWindow> visitWindowOf(int dayIndex) {
        return windowOf(dayIndex).map(w -> new DayWindow(w.start().isBefore(DAY_START) ? DAY_START : w.start(),
                w.end().isAfter(DAY_END) ? DAY_END : w.end())).filter(w -> w.start().isBefore(w.end()));
    }

    /**
     * Giờ xong muộn nhất của một nơi: quá 21:00 chỉ khi phương án không phải Thong thả, nơi hợp buổi tối và biết giờ mở
     * cửa (TASK-162 §6.2). Khung ngày, giờ mở cửa xét riêng.
     *
     * @param pace {@code null} khi chưa gắn nhịp
     */
    static LocalTime latestVisitEnd(OptionPace pace, SchedulablePlace place, boolean isEveningPlace) {
        return pace != null && pace != OptionPace.RELAXED && isEveningPlace && place.isOpeningHoursKnown()
                ? WIDE_DAY_END : DAY_END;
    }

    /**
     * Giờ tham quan còn lại dưới 2 giờ (hoặc không còn) do giờ đi, giờ về (AC-BE-24.4, BRULE-ATP-45), hoặc do giờ tạo khi
     * bật {@link #wideDay} (AC-T162-7).
     */
    public boolean isShortDay(int dayIndex) {
        boolean cut = isCutByDeparture(dayIndex) || isLastDay(dayIndex) && returnTime != null
                || wideDay && startsAtCreation(dayIndex);
        return cut && visitWindowOf(dayIndex).map(w -> w.length().compareTo(SHORT_WINDOW) < 0).orElse(true);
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
