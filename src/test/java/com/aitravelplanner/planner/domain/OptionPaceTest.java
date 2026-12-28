package com.aitravelplanner.planner.domain;

import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.domain.DaySelection.IntercityLeg;
import com.aitravelplanner.planner.domain.ScheduledPlan.Activity;
import com.aitravelplanner.planner.domain.ScheduledPlan.Day;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.aitravelplanner.planner.domain.GapFillerTest.at;
import static com.aitravelplanner.planner.domain.GapFillerTest.pinned;
import static com.aitravelplanner.planner.domain.GapFillerTest.t;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.BUFFER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.CREATED_EARLIER;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.DA_NANG;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.HOI_AN;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.MONDAY;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.frame;
import static com.aitravelplanner.planner.domain.PlanSchedulerTest.placeId;
import static org.assertj.core.api.Assertions.assertThat;

/** TASK-138 §10 TC-01 → TC-03 — trần số nơi của ngày theo nhịp đi (§6.1). */
class OptionPaceTest {

    static List<Integer> caps(TripFrame frame, Day day) {
        return Arrays.stream(OptionPace.values()).map(p -> p.capOf(frame, day, BUFFER)).toList();
    }

    static Day day(IntercityLeg leg, Activity... activities) {
        return new Day(MONDAY, 1, DA_NANG, List.of(activities), leg);
    }

    /** Hoạt động giữ lại tại quán ăn: chiếm giờ nhưng không phải nơi tham quan. */
    static Activity pinnedDining(int n, String start, String end) {
        SchedulablePlace dining = new SchedulablePlace(placeId(n), PlaceType.DINING, 60, null, Set.of());
        return new Activity(new UUID(1L, n), MONDAY, t(start), t(end), dining, true, false);
    }

    @ParameterizedTest
    @CsvSource({"08:00, 21:00, 4, 3, 2", "08:00, 16:00, 4, 3, 2", "08:00, 15:59, 3, 2, 1", "08:00, 13:00, 3, 2, 1",
            "08:00, 12:59, 2, 1, 1", "08:00, 10:00, 2, 1, 1", "08:00, 09:59, 1, 1, 1"})
    void tc01_capByUsableHours(LocalTime from, LocalTime to, int packed, int balanced, int relaxed) {
        assertThat(caps(frame(1, from, to, CREATED_EARLIER), day(null))).containsExactly(packed, balanced, relaxed);
    }

    @Test
    void tc01_noWindow_zero() {
        // Giờ về trước giờ bắt đầu ngày ⇒ ngày không có khung giờ.
        assertThat(caps(frame(1, null, t("07:00"), CREATED_EARLIER), day(null))).containsExactly(0, 0, 0);
    }

    @Test
    void tc02_intercityLegReducesHours_unknownLegUsesBuffer() {
        TripFrame frame = frame(1, null, null, CREATED_EARLIER);

        assertThat(caps(frame, day(new IntercityLeg(HOI_AN, DA_NANG, 360)))).containsExactly(3, 2, 1);
        assertThat(caps(frame, day(new IntercityLeg(HOI_AN, DA_NANG, null)))).containsExactly(4, 3, 2);
    }

    @Test
    void legLongerThanWindow_countsAsUnderTwoHours() {
        assertThat(caps(frame(1, t("18:00"), null, CREATED_EARLIER), day(new IntercityLeg(HOI_AN, DA_NANG, 600))))
                .containsExactly(0, 0, 0);
    }

    /** TC-01b: khung 08:00–21:00 = 780 phút. */
    @Test
    void tc01b_legEqualToWindow_zero_oneMinuteShorter_one() {
        TripFrame frame = frame(1, null, null, CREATED_EARLIER);

        assertThat(caps(frame, day(new IntercityLeg(HOI_AN, DA_NANG, 780)))).containsExactly(0, 0, 0);
        assertThat(caps(frame, day(new IntercityLeg(HOI_AN, DA_NANG, 779)))).containsExactly(1, 1, 1);
        assertThat(caps(frame, day(new IntercityLeg(HOI_AN, DA_NANG, 780), pinned(1, "08:00", "09:00"))))
                .containsExactly(1, 1, 1);
    }

    @Test
    void tc03_retainedAboveCap_capEqualsRetained_diningNotCounted() {
        TripFrame frame = frame(1, null, null, CREATED_EARLIER);
        Day five = day(null, pinned(1, "08:00", "09:00"), pinned(2, "10:00", "11:00"), pinned(3, "12:00", "13:00"),
                pinned(4, "14:00", "15:00"), pinned(5, "16:00", "17:00"));
        Day mixed = day(null, pinned(1, "08:00", "09:00"), pinnedDining(2, "11:30", "12:30"),
                pinnedDining(3, "18:00", "19:00"));

        assertThat(caps(frame, five)).containsExactly(5, 5, 5);
        assertThat(caps(frame, mixed)).containsExactly(4, 3, 2);
        assertThat(OptionPace.placesIn(mixed)).isEqualTo(1);
    }

    @Test
    void retainedOnDayWithoutWindow_kept_notRetainedDoesNotRaiseCap() {
        TripFrame closed = frame(1, null, t("07:00"), CREATED_EARLIER);

        assertThat(caps(closed, day(null, pinned(1, "08:00", "09:00")))).containsExactly(1, 1, 1);
        assertThat(caps(closed, day(null, at(1, "08:00", "09:00")))).containsExactly(0, 0, 0);
    }
}
