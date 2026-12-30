package com.aitravelplanner.planner.domain;

import com.aitravelplanner.place.domain.Place;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Objects;
import java.util.UUID;

/**
 * Hoạt động của lịch trình đã lưu được giữ nguyên khi tạo lại (TASK-023 FR-T023-1; AC-BE-35.1): đã ghim hoặc đã sửa tay.
 * Mọi phương án tạo lại chứa đúng một hoạt động cùng ngày, giờ, địa điểm và hai cờ.
 *
 * @param customPlace nơi người dùng tự thêm, điểm đến là của ngày đang giữ; {@code null} khi là nơi có sẵn (TASK-179)
 */
public record RetainedActivity(LocalDate date, UUID placeId, LocalTime startTime, LocalTime endTime, boolean pinned,
                               boolean manuallyEdited, Place customPlace) {

    public RetainedActivity {
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(placeId, "placeId");
        Objects.requireNonNull(startTime, "startTime");
        Objects.requireNonNull(endTime, "endTime");
        if (!pinned && !manuallyEdited) {
            throw new IllegalArgumentException("retained activity must be pinned or manually edited");
        }
        if (customPlace != null && (!customPlace.id().equals(placeId) || !customPlace.origin().isCustom())) {
            throw new IllegalArgumentException("custom place must be the retained place");
        }
    }

    /** Hoạt động ở nơi có sẵn. */
    public RetainedActivity(LocalDate date, UUID placeId, LocalTime startTime, LocalTime endTime, boolean pinned,
                            boolean manuallyEdited) {
        this(date, placeId, startTime, endTime, pinned, manuallyEdited, null);
    }

    public boolean isCustom() {
        return customPlace != null;
    }

    /** Hoạt động của phương án có đúng ngày, giờ, địa điểm và hai cờ của hoạt động giữ lại. */
    public boolean matches(ScheduledPlan.Activity a) {
        return date.equals(a.date()) && placeId.equals(a.place().id()) && startTime.equals(a.startTime())
                && endTime.equals(a.endTime()) && pinned == a.pinned() && manuallyEdited == a.manuallyEdited();
    }
}
