package com.aitravelplanner.itinerary.domain;

import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Cảnh báo trên hoạt động của lịch trình đã lưu ({@code itinerary-api.md} §3.4), tính khi đọc (TASK-016 §6) — hàm
 * thuần, cùng quy tắc bộ kiểm TASK-009 nhưng chỉ cảnh báo, không chặn. Phương án thay thế có vi phạm ⇒ vi phạm thành
 * đúng các cảnh báo này (AC-BE-36.4).
 */
public final class ActivityWarnings {

    private ActivityWarnings() {
    }

    public enum Type {
        TIME_OVERLAP("time_overlap"),
        OUTSIDE_OPENING_HOURS("outside_opening_hours"),
        OPENING_HOURS_UNKNOWN("opening_hours_unknown");

        private final String value;

        Type(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    /** @param relatedActivityId hoạt động chồng giờ, chỉ khi {@link Type#TIME_OVERLAP} */
    public record Warning(Type type, UUID relatedActivityId) {
    }

    /** Một hoạt động của cùng một ngày. */
    public record Slot(UUID activityId, LocalDate date, LocalTime start, LocalTime end, Place place) {

        public Slot {
            Objects.requireNonNull(activityId, "activityId");
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(start, "start");
            Objects.requireNonNull(end, "end");
            Objects.requireNonNull(place, "place");
        }
    }

    /**
     * Cảnh báo của từng hoạt động trong một ngày (mọi hoạt động đều có khoá, danh sách rỗng khi không có cảnh báo).
     * Xếp theo giờ bắt đầu; bắt đầu trước giờ kết thúc muộn nhất của các hoạt động trước ⇒ {@code time_overlap} với
     * hoạt động đó.
     */
    public static Map<UUID, List<Warning>> of(List<Slot> day) {
        Map<UUID, List<Warning>> out = new LinkedHashMap<>();
        List<Slot> sorted = day.stream()
                .sorted(Comparator.comparing(Slot::start).thenComparing(Slot::end))
                .toList();
        Slot latestEnding = null;
        for (Slot s : sorted) {
            List<Warning> ws = new ArrayList<>();
            if (latestEnding != null && s.start().isBefore(latestEnding.end())) {
                ws.add(new Warning(Type.TIME_OVERLAP, latestEnding.activityId()));
            }
            if (latestEnding == null || s.end().isAfter(latestEnding.end())) {
                latestEnding = s;
            }
            openingHours(s).ifPresent(t -> ws.add(new Warning(t, null)));
            out.put(s.activityId(), List.copyOf(ws));
        }
        return out;
    }

    private static java.util.Optional<Type> openingHours(Slot s) {
        // Nơi người dùng tự thêm: giờ mở cửa luôn chưa biết, cảnh báo không giúp gì (TASK-170 §6.2)
        if (s.place().origin().isCustom()) {
            return java.util.Optional.empty();
        }
        Place.OpeningHours hours = s.place().openingHours();
        if (hours != null && hours.closedDates() != null && hours.closedDates().contains(s.date())) {
            return java.util.Optional.of(Type.OUTSIDE_OPENING_HOURS);
        }
        if (hours == null || hours.status() != DataStatus.KNOWN || hours.weekly() == null) {
            return java.util.Optional.of(Type.OPENING_HOURS_UNKNOWN);
        }
        int dow = s.date().getDayOfWeek().getValue();
        boolean covered = hours.weekly().stream()
                .filter(d -> d.dayOfWeek() == dow && !d.closed() && d.periods() != null)
                .flatMap(d -> d.periods().stream())
                .anyMatch(p -> !s.start().isBefore(p.open()) && !s.end().isAfter(p.close()));
        return covered ? java.util.Optional.empty() : java.util.Optional.of(Type.OUTSIDE_OPENING_HOURS);
    }
}
