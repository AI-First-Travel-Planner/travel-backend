package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;
import com.aitravelplanner.planner.domain.TripFrame.DayWindow;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Các quãng phải chừa của một ngày trước khi đặt nơi tham quan: bữa ăn, cà phê, nhận và trả phòng (TASK-161 §6.1,
 * AC-BE-23.16). Hàm thuần. Giờ tính bằng phút trong ngày.
 *
 * @param start         đầu khung ngày, sau chặng liên tỉnh nếu có
 * @param end           cuối khung ngày; {@code end <= start} ⇒ ngày không còn giờ nào
 * @param anchors       quãng cần chừa, theo thứ tự trong ngày; chưa bỏ quãng nào vì thiếu chỗ cho nơi tham quan
 * @param lunchBlocked  hoạt động giữ lại chiếm hết chỗ của bữa trưa, kể cả khoảng dời
 * @param dinnerBlocked như trên, bữa tối
 */
public record DayAnchors(int start, int end, List<Anchor> anchors, boolean lunchBlocked, boolean dinnerBlocked) {

    /** Lưới giờ bắt đầu của mọi quãng và nơi tham quan (TASK-161 §6.2). */
    static final int GRID_MINUTES = 15;

    private static final int CHECK_IN_NEEDS_DAY_UNTIL = at(15, 0);

    public enum Kind {
        BREAKFAST, CHECK_OUT, LUNCH, CAFE, CHECK_IN, DINNER
    }

    /** Quãng dài {@code minutes} phút, nằm trọn trong {@code from}–{@code to}. */
    public record Anchor(Kind kind, int minutes, LocalTime from, LocalTime to) {
    }

    /**
     * Khoảng của một bữa, khoảng dời khi hoạt động giữ lại chiếm chỗ, và giờ bắt đầu để hoạt động giữ lại tại quán ăn được
     * tính là bữa đó.
     */
    private record Meal(Kind kind, int from, int to, int movedFrom, int movedTo, int mealStartFrom, int mealStartTo) {
    }

    private static final int MEAL_MINUTES = 60;
    private static final Meal LUNCH = new Meal(Kind.LUNCH, at(11, 0), at(14, 0), at(10, 30), at(15, 30), at(10, 30),
            at(14, 30));
    private static final Meal DINNER = new Meal(Kind.DINNER, at(17, 0), at(21, 0), at(16, 30), at(22, 0), at(16, 30),
            at(20, 30));

    public DayAnchors {
        anchors = List.copyOf(anchors);
    }

    /**
     * @param isRestaurant địa điểm là quán ăn, không phải quán cà phê
     * @param bufferMins   thời gian đi giữa một quãng và mục liền kề, vì chưa biết quán ăn, khách sạn ở đâu
     * @param legs         thời gian chặng giữa hai hoạt động giữ lại
     */
    public static DayAnchors of(TripFrame frame, ScheduledPlan plan, int dayIndex, Predicate<UUID> isRestaurant,
                                int bufferMins, LegTimes legs) {
        Objects.requireNonNull(isRestaurant, "isRestaurant");
        Day day = plan.days().get(dayIndex - 1);
        Optional<DayWindow> window = frame.windowOf(dayIndex);
        if (window.isEmpty()) {
            return new DayAnchors(0, 0, List.of(), false, false);
        }
        int start = minutes(window.get().start());
        int end = minutes(window.get().end());
        if (day.intercityLeg() != null) {
            // Chặng tính từ 08:00 như bộ xếp giờ và trần số nơi, dù khung ngày mở từ 07:00 (TASK-162).
            Integer travel = day.intercityLeg().durationMinutes();
            start = Math.max(start, minutes(TripFrame.DAY_START)) + (travel != null ? travel : bufferMins);
        }
        List<Activity> kept = sorted(day.activities().stream().filter(Activity::isRetained).toList());
        Room room = new Room(start, end, kept, bufferMins, legs, GRID_MINUTES);

        List<Anchor> anchors = new ArrayList<>();
        room.add(anchors, Kind.BREAKFAST, 45, start, at(9, 30));
        // Ngày chuyển điểm đến: khách đã trả phòng trước chặng liên tỉnh, ngoài khung này.
        if (frame.calendarDays() > 1 && frame.isLastDay(dayIndex) && !day.isIntercityTravelDay()) {
            room.add(anchors, Kind.CHECK_OUT, 30, start, at(12, 0));
        }
        MealPlace lunch = mealPlace(LUNCH, room, isRestaurant);
        MealPlace dinner = mealPlace(DINNER, room, isRestaurant);
        if (lunch.anchor() != null) {
            anchors.add(lunch.anchor());
        }
        if (lunch.inDay() && dinner.inDay()) {
            room.add(anchors, Kind.CAFE, 45, at(12, 30), at(17, 30));
        }
        boolean firstAtDestination = dayIndex == 1
                || !plan.days().get(dayIndex - 2).destinationId().equals(day.destinationId());
        if (firstAtDestination && !frame.isLastDay(dayIndex) && end >= CHECK_IN_NEEDS_DAY_UNTIL) {
            room.add(anchors, Kind.CHECK_IN, 60, at(14, 0), end);
        }
        if (dinner.anchor() != null) {
            anchors.add(dinner.anchor());
        }
        return new DayAnchors(start, end, anchors, lunch.blocked(), dinner.blocked());
    }

    /**
     * Bữa trưa, bữa tối đã chừa mà ngày {@code before} còn đủ chỗ thì ngày {@code after} cũng còn (TASK-161 §6.4).
     */
    public boolean keepsMeals(Day before, Day after, int bufferMins, LegTimes legs) {
        return anchors.stream().filter(DayAnchors::isMeal)
                .allMatch(a -> !hasRoom(a, before, bufferMins, legs) || hasRoom(a, after, bufferMins, legs));
    }

    /** Bữa {@code meal} không có chỗ trong ngày: hoạt động giữ lại chiếm hết, hoặc giờ của {@code day} không chừa đủ. */
    public boolean misses(Kind meal, Day day, int bufferMins, LegTimes legs) {
        boolean blocked = meal == Kind.LUNCH ? lunchBlocked : dinnerBlocked;
        return blocked || anchors.stream().anyMatch(a -> a.kind() == meal && !hasRoom(a, day, bufferMins, legs));
    }

    private boolean hasRoom(Anchor a, Day day, int bufferMins, LegTimes legs) {
        return new Room(start, end, sorted(day.activities()), bufferMins, legs, 1)
                .holds(a.minutes(), minutes(a.from()), minutes(a.to()));
    }

    private static boolean isMeal(Anchor a) {
        return a.kind() == Kind.LUNCH || a.kind() == Kind.DINNER;
    }

    /**
     * @param anchor  quãng phải chừa, {@code null} khi không chừa
     * @param inDay   ngày có bữa này: có quãng chừa, hoặc hoạt động giữ lại đã là bữa đó
     * @param blocked khung ngày đủ giờ cho bữa này nhưng hoạt động giữ lại chiếm hết chỗ
     */
    private record MealPlace(Anchor anchor, boolean inDay, boolean blocked) {
    }

    private static MealPlace mealPlace(Meal meal, Room room, Predicate<UUID> isRestaurant) {
        if (Math.min(room.end, meal.to()) - Math.max(room.start, meal.from()) < MEAL_MINUTES) {
            return new MealPlace(null, false, false);
        }
        if (room.blocks.stream().anyMatch(a -> isRestaurant.test(a.place().id())
                && minutes(a.startTime()) >= meal.mealStartFrom() && minutes(a.startTime()) <= meal.mealStartTo())) {
            return new MealPlace(null, true, false);
        }
        Anchor anchor = room.anchor(meal.kind(), MEAL_MINUTES, meal.from(), meal.to())
                .or(() -> room.anchor(meal.kind(), MEAL_MINUTES, meal.movedFrom(), meal.movedTo())).orElse(null);
        return new MealPlace(anchor, anchor != null, anchor == null);
    }

    /** Chỗ trống của ngày quanh các hoạt động đã có giờ. */
    private static final class Room {
        private final int start;
        private final int end;
        private final List<Activity> blocks;
        private final int bufferMins;
        private final LegTimes legs;
        private final int grid;

        Room(int start, int end, List<Activity> blocks, int bufferMins, LegTimes legs, int grid) {
            this.start = start;
            this.end = end;
            this.blocks = blocks;
            this.bufferMins = bufferMins;
            this.legs = legs;
            this.grid = grid;
        }

        void add(List<Anchor> anchors, Kind kind, int minutes, int from, int to) {
            anchor(kind, minutes, from, to).ifPresent(anchors::add);
        }

        Optional<Anchor> anchor(Kind kind, int minutes, int from, int to) {
            int a = Math.max(start, from);
            int b = Math.min(end, to);
            return fits(minutes, a, b) ? Optional.of(new Anchor(kind, minutes, time(a), time(b))) : Optional.empty();
        }

        /**
         * Có quãng {@code minutes} phút trong {@code from}–{@code to}, cách hoạt động liền kề ít nhất khoảng đệm; giữa hai
         * hoạt động thì tổng thời gian đi không ngắn hơn đi thẳng. Giáp đầu, cuối khung ngày thì không cần đi.
         */
        boolean fits(int minutes, int from, int to) {
            Activity before = null;
            for (Activity next : blocks) {
                int earliest = earliest(before, from);
                int latest = Math.min(to, minutes(next.startTime()) - travelAfter(before, next));
                if (earliest + minutes <= latest) {
                    return true;
                }
                before = before == null || next.endTime().isAfter(before.endTime()) ? next : before;
            }
            return earliest(before, from) + minutes <= to;
        }

        /**
         * Như {@link #fits} nhưng thời gian rảnh ở hai bên quãng cũng dùng để đi được: giữa hai hoạt động có thể còn quãng
         * trả phòng, cà phê mà ngày đã có giờ không ghi lại. Mọi bữa {@link DaySpreader} đã chừa đều đạt.
         */
        boolean holds(int minutes, int from, int to) {
            Activity before = null;
            for (Activity next : blocks) {
                int latest = Math.min(to, minutes(next.startTime()) - bufferMins);
                if (earliest(before, from) + minutes <= latest && (before == null
                        || minutes(next.startTime()) - minutes(before.endTime()) - minutes
                        >= legOrBuffer(legs, before.place(), next.place(), bufferMins))) {
                    return true;
                }
                before = before == null || next.endTime().isAfter(before.endTime()) ? next : before;
            }
            return earliest(before, from) + minutes <= to;
        }

        private int earliest(Activity before, int from) {
            int earliest = Math.max(start, from);
            if (before != null) {
                earliest = Math.max(earliest, minutes(before.endTime()) + bufferMins);
            }
            return ceil(earliest, grid);
        }

        private int travelAfter(Activity before, Activity next) {
            return before == null ? bufferMins
                    : remainingTravel(legOrBuffer(legs, before.place(), next.place(), bufferMins), bufferMins, bufferMins);
        }
    }

    /** Thời gian đi từ một quãng tới nơi kế tiếp khi đã đi {@code travelled} phút kể từ nơi trước. */
    static int remainingTravel(int direct, int travelled, int bufferMins) {
        return Math.max(bufferMins, direct - travelled);
    }

    static int legOrBuffer(LegTimes legs, SchedulablePlace from, SchedulablePlace to, int bufferMins) {
        Integer m = legs.minutes(from, to);
        return m != null ? m : bufferMins;
    }

    static List<Activity> sorted(List<Activity> activities) {
        return activities.stream().sorted(Comparator.comparing(Activity::startTime).thenComparing(Activity::endTime))
                .toList();
    }

    static int ceil(int minutes, int grid) {
        return (minutes + grid - 1) / grid * grid;
    }

    static int minutes(LocalTime time) {
        return at(time.getHour(), time.getMinute());
    }

    static LocalTime time(int minutes) {
        return LocalTime.of(minutes / 60, minutes % 60);
    }

    private static int at(int hour, int minute) {
        return hour * 60 + minute;
    }
}
