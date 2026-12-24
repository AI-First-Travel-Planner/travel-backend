package com.aitravelplanner.costing.domain;

import java.time.LocalTime;

/**
 * Bữa nào có trong một ngày lịch (TASK-080 §6 "Ngày thiếu giờ"): khung của ngày là 08:00–21:00, ngày đầu bắt đầu từ giờ
 * đi, ngày cuối kết thúc ở giờ về. Còn dưới 60 phút trong khung của bữa ⇒ không có bữa đó. Hàm thuần, dùng chung cho
 * chọn quán và tính tiền.
 *
 * @param lunch     còn đủ 60 phút trong 11:00–14:00
 * @param dinner    còn đủ 60 phút trong 17:00–21:00
 * @param breakfast tính bữa sáng: không khi ngày đầu đi sau 09:00 hoặc ngày cuối về trước 08:00 (giả định A1)
 * @param open      ngày còn khung giờ (dùng cho quán cà phê)
 */
public record MealSlots(boolean lunch, boolean dinner, boolean breakfast, boolean open) {

    public static final LocalTime DAY_START = LocalTime.of(8, 0);
    public static final LocalTime DAY_END = LocalTime.of(21, 0);
    public static final LocalTime LUNCH_FROM = LocalTime.of(11, 0);
    public static final LocalTime LUNCH_TO = LocalTime.of(14, 0);
    public static final LocalTime DINNER_FROM = LocalTime.of(17, 0);
    public static final LocalTime DINNER_TO = LocalTime.of(21, 0);
    public static final int MEAL_MINUTES = 60;
    static final LocalTime LATE_DEPARTURE = LocalTime.of(9, 0);

    /** Ngày không bị giờ đi, giờ về cắt. */
    public static final MealSlots ALL = new MealSlots(true, true, true, true);

    /**
     * @param dayIndex      1 = ngày đi
     * @param departureTime giờ đi, {@code null} nếu không có
     * @param returnTime    giờ về, {@code null} nếu không có
     */
    public static MealSlots of(int dayIndex, int calendarDays, LocalTime departureTime, LocalTime returnTime) {
        boolean first = dayIndex == 1 && departureTime != null;
        boolean last = dayIndex == calendarDays && returnTime != null;
        LocalTime start = first && departureTime.isAfter(DAY_START) ? departureTime : DAY_START;
        LocalTime end = last && returnTime.isBefore(DAY_END) ? returnTime : DAY_END;
        boolean breakfast = !(first && departureTime.isAfter(LATE_DEPARTURE))
                && !(last && returnTime.isBefore(DAY_START));
        return new MealSlots(fits(start, end, LUNCH_FROM, LUNCH_TO), fits(start, end, DINNER_FROM, DINNER_TO),
                breakfast, start.isBefore(end));
    }

    private static boolean fits(LocalTime start, LocalTime end, LocalTime from, LocalTime to) {
        int a = Math.max(start.toSecondOfDay(), from.toSecondOfDay());
        int b = Math.min(end.toSecondOfDay(), to.toSecondOfDay());
        return b - a >= MEAL_MINUTES * 60;
    }
}
