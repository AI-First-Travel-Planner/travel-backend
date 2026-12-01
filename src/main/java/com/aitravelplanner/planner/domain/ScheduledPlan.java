package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.DaySelection.IntercityLeg;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Phương án đã xếp giờ (TASK-009). Field khớp {@code Day}, {@code Activity}, {@code UnscheduledSuggestion} của
 * {@code itinerary-api.md} §3.3 → §3.5; map sang DTO ở TASK-012.
 *
 * @param dropped địa điểm AI đã chọn nhưng không xếp được (đóng cửa, hết chỗ) — chỉ dùng nội bộ cho bước sửa
 *                (TASK-011), không ra API
 */
public record ScheduledPlan(List<Day> days, List<UnscheduledSuggestion> unscheduledSuggestions,
                            List<DroppedPlace> dropped) {

    public ScheduledPlan {
        days = List.copyOf(days);
        unscheduledSuggestions = List.copyOf(unscheduledSuggestions);
        dropped = List.copyOf(dropped);
    }

    /**
     * @param intercityLeg chặng liên tỉnh đầu ngày, {@code null} nếu không có
     */
    public record Day(LocalDate date, int dayIndex, UUID destinationId, List<Activity> activities,
                      IntercityLeg intercityLeg) {

        public Day {
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(destinationId, "destinationId");
            activities = List.copyOf(activities);
        }

        /**
         * Ngày di chuyển liên tỉnh — suy ra từ chặng, không nhận cờ tự khai (⏳ quyết-định-tạm OQ-BE-06):
         * có chặng liên tỉnh đi từ điểm đến khác và tới đúng điểm đến của ngày.
         */
        public boolean isIntercityTravelDay() {
            return intercityLeg != null
                    && !intercityLeg.fromDestinationId().equals(intercityLeg.toDestinationId())
                    && intercityLeg.toDestinationId().equals(destinationId);
        }
    }

    public record Activity(UUID id, LocalDate date, LocalTime startTime, LocalTime endTime, SchedulablePlace place) {

        public Activity {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(startTime, "startTime");
            Objects.requireNonNull(endTime, "endTime");
            Objects.requireNonNull(place, "place");
        }
    }

    /** @param date gắn ngày khi {@code NO_TIME_SLOT}; {@code null} khi {@code VISIT_DURATION_UNKNOWN} (§3.5) */
    public record UnscheduledSuggestion(SchedulablePlace place, UnscheduledReason reason, LocalDate date) {
    }

    public enum UnscheduledReason {
        VISIT_DURATION_UNKNOWN("visit_duration_unknown"),
        NO_TIME_SLOT("no_time_slot");

        private final String value;

        UnscheduledReason(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public record DroppedPlace(SchedulablePlace place, LocalDate date, DropReason reason) {
    }

    public enum DropReason {
        /** Đóng cả ngày đó. */
        CLOSED_ON_DATE,
        /** Không còn khoảng nào vừa thời lượng trong giờ mở cửa và khung giờ ngày. */
        NO_FITTING_SLOT
    }
}
