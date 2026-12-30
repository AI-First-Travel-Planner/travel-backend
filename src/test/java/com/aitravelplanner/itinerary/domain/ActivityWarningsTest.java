package com.aitravelplanner.itinerary.domain;

import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.itinerary.domain.ActivityWarnings.Slot;
import com.aitravelplanner.itinerary.domain.ActivityWarnings.Type;
import com.aitravelplanner.itinerary.domain.ActivityWarnings.Warning;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.routing.application.RoutingFakes;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-016 §6 — cảnh báo hoạt động tính khi đọc lịch trình (AC-T016-4). */
class ActivityWarningsTest {

    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final List<Place> PLACES = new MockPlaceSource().placesOf(DA_NANG);
    /** 08:00–17:00 mỗi ngày. */
    static final Place OPEN_8_17 = place("01900000-0000-7000-8000-0000000e0201");
    static final Place HOURS_UNKNOWN = place("01900000-0000-7000-8000-0000000e0202");
    /** Đóng thứ Hai. */
    static final Place CLOSED_MONDAY = place("01900000-0000-7000-8000-0000000e0206");
    static final LocalDate TUESDAY = LocalDate.of(2026, 12, 1).with(TemporalAdjusters.nextOrSame(DayOfWeek.TUESDAY));
    static final LocalDate MONDAY = TUESDAY.minusDays(1);

    static Place place(String id) {
        return PLACES.stream().filter(p -> p.id().toString().equals(id)).findFirst().orElseThrow();
    }

    static Slot slot(LocalDate date, String start, String end, Place place) {
        return new Slot(UUID.randomUUID(), date, LocalTime.parse(start), LocalTime.parse(end), place);
    }

    @Test
    void withinKnownHours_noWarning() {
        Slot a = slot(TUESDAY, "09:00", "10:00", OPEN_8_17);
        assertThat(ActivityWarnings.of(List.of(a)).get(a.activityId())).isEmpty();
    }

    @Test
    void outsideKnownHours_outsideOpeningHours() {
        Slot a = slot(TUESDAY, "16:30", "17:30", OPEN_8_17);
        assertThat(ActivityWarnings.of(List.of(a)).get(a.activityId()))
                .containsExactly(new Warning(Type.OUTSIDE_OPENING_HOURS, null));
    }

    @Test
    void closedDay_outsideOpeningHours() {
        Slot a = slot(MONDAY, "09:00", "10:00", CLOSED_MONDAY);
        Slot b = slot(TUESDAY, "09:00", "10:00", CLOSED_MONDAY);
        assertThat(ActivityWarnings.of(List.of(a)).get(a.activityId()))
                .containsExactly(new Warning(Type.OUTSIDE_OPENING_HOURS, null));
        assertThat(ActivityWarnings.of(List.of(b)).get(b.activityId())).isEmpty();
    }

    @Test
    void unknownHours_openingHoursUnknown() {
        Slot a = slot(TUESDAY, "22:00", "23:00", HOURS_UNKNOWN);
        assertThat(ActivityWarnings.of(List.of(a)).get(a.activityId()))
                .containsExactly(new Warning(Type.OPENING_HOURS_UNKNOWN, null));
    }

    @Test
    void overlap_timeOverlapWithRelatedActivity_inputOrderIrrelevant() {
        Slot first = slot(TUESDAY, "09:00", "11:00", OPEN_8_17);
        Slot second = slot(TUESDAY, "10:00", "10:30", OPEN_8_17);
        Slot third = slot(TUESDAY, "10:45", "12:00", OPEN_8_17);
        Map<UUID, List<Warning>> w = ActivityWarnings.of(List.of(third, second, first));
        assertThat(w.get(first.activityId())).isEmpty();
        assertThat(w.get(second.activityId())).containsExactly(new Warning(Type.TIME_OVERLAP, first.activityId()));
        assertThat(w.get(third.activityId())).containsExactly(new Warning(Type.TIME_OVERLAP, first.activityId()));
    }

    @Test
    void adjacentActivities_noOverlap_valuesMatchContract() {
        Slot a = slot(TUESDAY, "09:00", "10:00", OPEN_8_17);
        Slot b = slot(TUESDAY, "10:00", "11:00", OPEN_8_17);
        Map<UUID, List<Warning>> w = ActivityWarnings.of(List.of(a, b));
        assertThat(w.get(b.activityId())).isEmpty();
        assertThat(Type.TIME_OVERLAP.value()).isEqualTo("time_overlap");
        assertThat(Type.OUTSIDE_OPENING_HOURS.value()).isEqualTo("outside_opening_hours");
        assertThat(Type.OPENING_HOURS_UNKNOWN.value()).isEqualTo("opening_hours_unknown");
    }

    /** TASK-170 TC-07 — nơi tự thêm không có giờ mở cửa để cảnh báo, chỉ còn chồng giờ. */
    @Test
    void task170_tc07_customPlace_onlyOverlap() {
        Slot a = slot(TUESDAY, "09:00", "11:00", OPEN_8_17);
        Slot b = slot(TUESDAY, "10:00", "12:00", RoutingFakes.pinned(1, null, null));

        assertThat(ActivityWarnings.of(List.of(a, b)).get(b.activityId()))
                .containsExactly(new Warning(Type.TIME_OVERLAP, a.activityId()));
    }
}
