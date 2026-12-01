package com.aitravelplanner.planner.domain;

import com.aitravelplanner.place.domain.Place.PlaceType;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Phần của địa điểm mà bộ xếp giờ và bộ kiểm cần (TASK-009). Ánh xạ từ {@code Place} ở TASK-011.
 * Thiếu ≠ 0: {@code visitMinutes = null} là chưa biết thời lượng; {@code openingPeriods = null} là chưa biết giờ mở cửa.
 * Giờ mở cửa đã biết mà không có ca nào vào một thứ trong tuần ⇒ đóng cả ngày thứ đó.
 */
public record SchedulablePlace(UUID id, PlaceType type, Integer visitMinutes, List<OpeningPeriod> openingPeriods,
                               Set<LocalDate> closedDates) {

    public SchedulablePlace {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        if (visitMinutes != null && visitMinutes <= 0) {
            throw new IllegalArgumentException("visitMinutes must be positive or null");
        }
        openingPeriods = openingPeriods == null ? null : List.copyOf(openingPeriods);
        closedDates = closedDates == null ? Set.of() : Set.copyOf(closedDates);
    }

    public boolean isOpeningHoursKnown() {
        return openingPeriods != null;
    }

    /** Đóng cả ngày: ngày nằm trong {@code closedDates}, hoặc giờ mở cửa đã biết mà không có ca nào vào thứ đó. */
    public boolean isClosedOn(LocalDate date) {
        if (closedDates.contains(date)) {
            return true;
        }
        return isOpeningHoursKnown() && periodsOn(date).isEmpty();
    }

    /** Các ca mở cửa vào ngày đó, theo giờ mở tăng dần. Rỗng khi chưa biết giờ mở cửa. */
    public List<OpeningPeriod> periodsOn(LocalDate date) {
        if (!isOpeningHoursKnown()) {
            return List.of();
        }
        DayOfWeek dow = date.getDayOfWeek();
        return openingPeriods.stream()
                .filter(p -> p.day() == dow)
                .sorted(java.util.Comparator.comparing(OpeningPeriod::opensAt))
                .toList();
    }

    /** Một ca mở cửa trong ngày. Ca qua đêm chưa hỗ trợ — dữ liệu mẫu 6 điểm đến không có ca qua đêm. */
    public record OpeningPeriod(DayOfWeek day, LocalTime opensAt, LocalTime closesAt) {

        public OpeningPeriod {
            Objects.requireNonNull(day, "day");
            Objects.requireNonNull(opensAt, "opensAt");
            Objects.requireNonNull(closesAt, "closesAt");
            if (!closesAt.isAfter(opensAt)) {
                throw new IllegalArgumentException("closesAt must be after opensAt");
            }
        }

        public boolean covers(LocalTime start, LocalTime end) {
            return !start.isBefore(opensAt) && !end.isAfter(closesAt);
        }
    }
}
