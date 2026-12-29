package com.aitravelplanner.planner.domain;

import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;

/**
 * Nhịp đi của phương án (CR-015, BRULE-ATP-51; TASK-138), khai từ dày tới thưa. Số nơi tối đa mỗi ngày chỉ khai ở đây
 * (CR-015 S2: đổi số thì sửa bảng hằng này). "Nơi" là hoạt động có giờ tại điểm tham quan, tính cả hoạt động giữ lại.
 */
public enum OptionPace {
    /** Khám phá nhiều. */
    PACKED("packed", 4, 3, 2, 1),
    /** Vừa phải. */
    BALANCED("balanced", 3, 2, 1, 1),
    /** Thong thả. */
    RELAXED("relaxed", 2, 1, 1, 1);

    private static final int FULL_DAY_SECONDS = 8 * 3600;
    private static final int HALF_DAY_SECONDS = 5 * 3600;
    private static final int SHORT_DAY_SECONDS = 2 * 3600;

    private final String value;
    private final int fullDay;
    private final int halfDay;
    private final int shortDay;
    private final int underTwoHours;

    OptionPace(String value, int fullDay, int halfDay, int shortDay, int underTwoHours) {
        this.value = value;
        this.fullDay = fullDay;
        this.halfDay = halfDay;
        this.shortDay = shortDay;
        this.underTwoHours = underTwoHours;
    }

    public String value() {
        return value;
    }

    /**
     * Số nơi tối đa của ngày (TASK-138 §6.1). Giờ còn xếp được = phần 08:00–21:00 của khung ngày trừ chặng liên tỉnh;
     * không trừ hoạt động giữ lại. Số nơi giữ lại lớn hơn ⇒ bằng số nơi giữ lại.
     *
     * @param unknownLegBufferMins khoảng đệm trừ đi khi chưa biết thời gian chặng liên tỉnh, như bộ xếp giờ
     */
    public int capOf(TripFrame frame, Day day, int unknownLegBufferMins) {
        int cap = frame.visitWindowOf(day.dayIndex()).map(window -> {
            long usable = window.length().toSeconds();
            if (day.intercityLeg() != null) {
                Integer travel = day.intercityLeg().durationMinutes();
                usable -= 60L * (travel != null ? travel : unknownLegBufferMins);
            }
            return capOfSeconds(usable);
        }).orElse(0);
        int retained = (int) day.activities().stream().filter(a -> a.isRetained() && isPlace(a)).count();
        return Math.max(cap, retained);
    }

    private int capOfSeconds(long usable) {
        return usable <= 0 ? 0 // chặng liên tỉnh chiếm hết ngày
                : usable >= FULL_DAY_SECONDS ? fullDay
                : usable >= HALF_DAY_SECONDS ? halfDay
                : usable >= SHORT_DAY_SECONDS ? shortDay
                : underTwoHours;
    }

    /** Số nơi của ngày. */
    public static int placesIn(Day day) {
        return (int) day.activities().stream().filter(OptionPace::isPlace).count();
    }

    /** Hoạt động giữ lại tại quán ăn, chỗ ở chiếm giờ nhưng không phải "nơi". */
    static boolean isPlace(Activity activity) {
        return activity.place().type() == PlaceType.ATTRACTION;
    }
}
