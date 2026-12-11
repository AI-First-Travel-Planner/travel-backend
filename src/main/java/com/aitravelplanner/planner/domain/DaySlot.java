package com.aitravelplanner.planner.domain;

import java.time.LocalTime;

/**
 * Buổi trong ngày mà AI đặt địa điểm vào (TASK-039 FR-T039-2). Mốc buổi là cận dưới giờ bắt đầu: hoạt động không bắt đầu
 * trước mốc của buổi nó thuộc về, nhưng được tràn sang giờ của buổi sau (Bình chốt 11/12/2026, AC-BE-23.8).
 */
public enum DaySlot {
    /** Không có mốc: bắt đầu từ đầu khung ngày ({@link TripFrame#DAY_START} hoặc giờ đi). */
    MORNING(null),
    AFTERNOON(LocalTime.of(12, 0)),
    EVENING(LocalTime.of(17, 0));

    private final LocalTime earliestStart;

    DaySlot(LocalTime earliestStart) {
        this.earliestStart = earliestStart;
    }

    /** Giờ bắt đầu sớm nhất của buổi (giờ địa phương), {@code null} nếu buổi không có mốc. */
    public LocalTime earliestStart() {
        return earliestStart;
    }
}
