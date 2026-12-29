package com.aitravelplanner.planner.domain;

import com.aitravelplanner.planner.domain.TripFrame.DayWindow;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static com.aitravelplanner.planner.domain.PlanSchedulerTest.CREATED_EARLIER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.DA_NANG;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.MONDAY;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.frame;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-162 §6.1, TC-01 → TC-03, TC-12 — khung ngày 07:00–22:00, giờ đi chỉ cắt chuyến trong ngày. */
class TripFrameTest {

    /** Khung khi bật {@code app.planner.day-spread}. {@code null} ⇒ không có giờ đi, giờ về. */
    static TripFrame wide(int days, String departure, String ret, LocalDateTime createdAt) {
        return new TripFrame(MONDAY, days, List.of(DA_NANG), time(departure), time(ret), createdAt, true);
    }

    /** Tạo vào chính ngày đi. */
    static LocalDateTime today(String time) {
        return LocalDateTime.of(MONDAY, LocalTime.parse(time));
    }

    static DayWindow window(String start, String end) {
        return new DayWindow(LocalTime.parse(start), LocalTime.parse(end));
    }

    private static LocalTime time(String hhmm) {
        return hhmm == null ? null : LocalTime.parse(hhmm);
    }

    @Test
    void tc01_threeDays_departureDoesNotCutFirstDay() {
        TripFrame f = wide(3, "13:00", null, CREATED_EARLIER);

        assertThat(f.windowOf(1)).contains(window("07:00", "22:00"));
        assertThat(f).extracting(x -> x.windowOf(1)).isEqualTo(wide(3, null, null, CREATED_EARLIER).windowOf(1));
        assertThat(f.windowOf(2)).contains(window("07:00", "22:00"));
        assertThat(f.visitWindowOf(1)).contains(window("08:00", "21:00"));
    }

    @Test
    void tc02_oneDay_departureCutsDay() {
        assertThat(wide(1, "13:00", null, CREATED_EARLIER).windowOf(1)).contains(window("13:00", "22:00"));
        assertThat(wide(1, "13:00", null, CREATED_EARLIER).visitWindowOf(1)).contains(window("13:00", "21:00"));
        assertThat(wide(1, "07:30", null, CREATED_EARLIER).windowOf(1)).contains(window("07:30", "22:00"));
        assertThat(wide(1, "05:00", null, CREATED_EARLIER).windowOf(1)).contains(window("07:00", "22:00"));
    }

    @Test
    void tc03_startsToday_lateCreationIsAfter2100() {
        TripFrame at2030 = wide(1, null, null, today("20:30"));
        TripFrame at2101 = wide(1, null, null, today("21:01"));

        assertThat(at2030.windowOf(1)).contains(window("20:30", "22:00"));
        assertThat(at2030.visitWindowOf(1)).contains(window("20:30", "21:00"));
        assertThat(at2030.isLateCreationDay(1)).isFalse();
        assertThat(at2101.windowOf(1)).isEmpty();
        assertThat(at2101.visitWindowOf(1)).isEmpty();
        assertThat(at2101.isLateCreationDay(1)).isTrue();
        // 21:00 đúng thì còn khung, nhưng không còn phần tham quan.
        assertThat(wide(1, null, null, today("21:00")).windowOf(1)).contains(window("21:00", "22:00"));
        assertThat(wide(1, null, null, today("21:00")).visitWindowOf(1)).isEmpty();
    }

    @Test
    void tc12_startsToday_creationTimeWinsOverDeparture() {
        assertThat(wide(3, "18:00", null, today("10:07")).windowOf(1)).contains(window("10:30", "22:00"));
        assertThat(wide(3, "06:00", null, today("21:15")).windowOf(1)).isEmpty();
        assertThat(wide(3, null, null, today("05:10")).windowOf(1)).contains(window("07:00", "22:00"));
        // Chuyến trong ngày vẫn theo giờ đi.
        assertThat(wide(1, "18:00", null, today("10:07")).windowOf(1)).contains(window("18:00", "22:00"));
    }

    @Test
    void lastDay_endsAtReturn() {
        assertThat(wide(2, null, "15:00", CREATED_EARLIER).windowOf(2)).contains(window("07:00", "15:00"));
        assertThat(wide(2, null, "07:30", CREATED_EARLIER).windowOf(2)).contains(window("07:00", "07:30"));
        assertThat(wide(2, null, "07:30", CREATED_EARLIER).visitWindowOf(2)).isEmpty();
        assertThat(wide(2, null, "23:00", CREATED_EARLIER).windowOf(2)).contains(window("07:00", "22:00"));
    }

    @Test
    void ac12_flagOff_oldWindow() {
        LocalTime at13 = LocalTime.of(13, 0);

        assertThat(frame(3, at13, null, CREATED_EARLIER).windowOf(1)).contains(window("13:00", "21:00"));
        assertThat(frame(3, at13, null, CREATED_EARLIER).visitWindowOf(1)).contains(window("13:00", "21:00"));
        assertThat(frame(3, at13, null, CREATED_EARLIER).windowOf(2)).contains(window("08:00", "21:00"));
        assertThat(frame(3, null, null, today("20:01")).windowOf(1)).isEmpty();
    }
}
