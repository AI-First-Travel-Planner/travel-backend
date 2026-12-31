package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.account.application.TravelProfileService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.itinerary.domain.ItineraryReorder;
import com.aitravelplanner.itinerary.domain.ItineraryReorder.DayInput;
import com.aitravelplanner.itinerary.domain.ItineraryReorder.Stop;
import com.aitravelplanner.itinerary.domain.ItineraryReorder.StoredLeg;
import com.aitravelplanner.itinerary.domain.LegScope;
import com.aitravelplanner.routing.application.JobRoutes;
import com.aitravelplanner.routing.application.RouteService;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * Xem trước lịch trình sắp lại cho bớt thời gian đi đường ({@code itinerary-api.md} §2.10, TASK-071). Đọc lịch trình như
 * {@code GET} (trong giao dịch), gọi tuyến ngoài giao dịch, không ghi gì.
 */
@Service
public class ItineraryOptimizationService {

    private static final Logger log = LoggerFactory.getLogger(ItineraryOptimizationService.class);

    private final ItineraryService itineraries;
    private final TripService trips;
    private final TravelProfileService profiles;
    private final RouteService routes;
    private final Clock clock;

    public ItineraryOptimizationService(ItineraryService itineraries, TripService trips,
                                        TravelProfileService profiles, RouteService routes, Clock clock) {
        this.itineraries = itineraries;
        this.trips = trips;
        this.profiles = profiles;
        this.routes = routes;
        this.clock = clock;
    }

    public ItineraryReorder.Result preview(AccountRef account, String tripId, int version) {
        ItineraryView view = itineraries.get(account, tripId);
        if (view.version() != version) {
            throw new ApiException(ErrorCode.ITINERARY_VERSION_CONFLICT,
                    Map.of(ItineraryEditService.DETAIL_CURRENT_VERSION, view.version()));
        }
        Trip trip = trips.get(account, tripId);
        JobRoutes jobRoutes = routes.forJob(effectiveMode(trip));
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(view.timezone())));
        List<DayInput> days = view.days().stream().map(ItineraryOptimizationService::input).toList();
        ItineraryReorder.Result result = ItineraryReorder.optimize(days, today,
                (from, to) -> jobRoutes.leg(from, to).minutes());
        long changed = result.days().stream()
                .filter(d -> d.status() == ItineraryReorder.DayStatus.CHANGED)
                .count();
        log.info("itinerary optimization preview tripId={} version={} outcome={} changedDays={} routeCalls={}",
                trip.id(), version, result.outcome().value(), changed, jobRoutes.calls());
        return result;
    }

    private static DayInput input(ItineraryView.Day d) {
        List<Stop> stops = d.activities().stream()
                .map(a -> new Stop(a.id(), a.startTime(), a.endTime(), a.place(), a.isPinned() || a.isManuallyEdited()))
                .toList();
        List<StoredLeg> legs = d.legs().stream()
                .filter(l -> LegScope.INTRACITY.value().equals(l.scope()))
                .filter(l -> l.fromActivityId() != null && l.toActivityId() != null)
                .map(l -> new StoredLeg(l.fromActivityId(), l.toActivityId(), l.durationMinutes()))
                .toList();
        return new DayInput(d.date(), d.dayIndex(), d.isIntercityTravelDay(), stops, legs);
    }

    /** Phương tiện hiệu lực: của chuyến đi, không có ⇒ của hồ sơ du lịch Trưởng nhóm (như {@code ItineraryLegRecalculator}). */
    private TransportMode effectiveMode(Trip trip) {
        if (trip.preferredTransport() != null) {
            return trip.preferredTransport();
        }
        var profile = profiles.get(new AccountRef(trip.accountId()));
        return profile == null ? null : profile.preferredTransport();
    }
}
