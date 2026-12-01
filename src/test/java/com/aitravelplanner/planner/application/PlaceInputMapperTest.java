package com.aitravelplanner.planner.application;

import com.aitravelplanner.costing.domain.CostCalculator.Price;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.planner.domain.SchedulablePlace;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-011 · §5.3 · ánh xạ {@code Place} sang đầu vào TASK-009/010, thiếu ≠ 0. */
class PlaceInputMapperTest {

    static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");
    static final List<Place> PLACES = new MockPlaceSource().placesOf(DA_NANG);

    static Place ss(int n) {
        return PLACES.get(n - 1);
    }

    @Test
    void fullData_knownDurationAndWeeklyPeriods() {
        SchedulablePlace p = PlaceInputMapper.toSchedulable(ss(1));

        assertThat(p.id()).isEqualTo(ss(1).id());
        assertThat(p.type()).isEqualTo(Place.PlaceType.ATTRACTION);
        assertThat(p.visitMinutes()).isEqualTo(45);
        assertThat(p.openingPeriods()).hasSize(7);
        assertThat(p.periodsOn(LocalDate.of(2026, 12, 8)))
                .containsExactly(new SchedulablePlace.OpeningPeriod(DayOfWeek.TUESDAY, LocalTime.of(8, 0),
                        LocalTime.of(17, 0)));
    }

    @Test
    void openingHoursUnknown_periodsNull() {
        assertThat(PlaceInputMapper.toSchedulable(ss(2)).openingPeriods()).isNull();
        assertThat(PlaceInputMapper.toSchedulable(ss(2)).isOpeningHoursKnown()).isFalse();
    }

    @Test
    void durationUnknown_visitMinutesNull() {
        assertThat(PlaceInputMapper.toSchedulable(ss(3)).visitMinutes()).isNull();
    }

    @Test
    void closedWeekday_noPeriodThatDay() {
        SchedulablePlace p = PlaceInputMapper.toSchedulable(ss(6));

        assertThat(p.isClosedOn(LocalDate.of(2026, 12, 7))).isTrue();
        assertThat(p.isClosedOn(LocalDate.of(2026, 12, 8))).isFalse();
    }

    @Test
    void ticketPrice_knownAmountWithSource_missingIsNullNotZero() {
        Price known = PlaceInputMapper.ticketPrice(ss(1));
        Price missing = PlaceInputMapper.ticketPrice(ss(4));

        assertThat(known.amountVnd()).isEqualTo(120_000L);
        assertThat(known.source().name()).isEqualTo("Dữ liệu mẫu (mock)");
        assertThat(missing.amountVnd()).isNull();
        assertThat(missing.source()).isNotNull();
    }
}
