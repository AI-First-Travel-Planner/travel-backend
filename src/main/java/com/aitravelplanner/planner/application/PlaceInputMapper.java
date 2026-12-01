package com.aitravelplanner.planner.application;

import com.aitravelplanner.costing.domain.CostCalculator.Price;
import com.aitravelplanner.costing.domain.CostEstimate.Source;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.planner.domain.SchedulablePlace;
import com.aitravelplanner.planner.domain.SchedulablePlace.OpeningPeriod;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Ánh xạ {@link Place} sang đầu vào bộ xếp giờ (TASK-009) và tính chi phí (TASK-010) — TASK-011 §5.3. Thiếu ≠ 0:
 * dữ liệu không biết thành {@code null}.
 */
public final class PlaceInputMapper {

    private PlaceInputMapper() {
    }

    public static SchedulablePlace toSchedulable(Place place) {
        Place.VisitDuration d = place.visitDuration();
        Integer minutes = d != null && d.status() == DataStatus.KNOWN ? d.minutes() : null;
        Place.OpeningHours hours = place.openingHours();
        List<OpeningPeriod> periods = null;
        Set<java.time.LocalDate> closedDates = Set.of();
        if (hours != null) {
            closedDates = hours.closedDates() == null ? Set.of() : Set.copyOf(hours.closedDates());
            if (hours.status() == DataStatus.KNOWN && hours.weekly() != null) {
                periods = new ArrayList<>();
                for (Place.DayHours day : hours.weekly()) {
                    if (day.closed() || day.periods() == null) {
                        continue;
                    }
                    for (Place.Period p : day.periods()) {
                        // Ca qua đêm chưa hỗ trợ (SchedulablePlace.OpeningPeriod) — bỏ ca đó, không đoán.
                        if (p.close().isAfter(p.open())) {
                            periods.add(new OpeningPeriod(DayOfWeek.of(day.dayOfWeek()), p.open(), p.close()));
                        }
                    }
                }
            }
        }
        return new SchedulablePlace(place.id(), place.type(), minutes, periods, closedDates);
    }

    /** Giá vé/người của địa điểm tham quan; thiếu giá ⇒ {@code Price(null)}. */
    public static Price ticketPrice(Place place) {
        Place.PlacePrice price = place.price();
        Long amount = price != null && price.status() == DataStatus.KNOWN ? price.amountVnd() : null;
        String name = price != null && price.source() != null ? price.source() : place.source();
        java.time.Instant updatedAt = price != null && price.updatedAt() != null ? price.updatedAt()
                : place.updatedAt();
        return new Price(amount, new Source(name, updatedAt));
    }
}
