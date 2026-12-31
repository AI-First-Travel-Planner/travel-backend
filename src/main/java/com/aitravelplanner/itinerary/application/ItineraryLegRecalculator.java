package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.account.application.TravelProfileService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.itinerary.domain.LegScope;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryDayEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryDayRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryLegEntity;
import com.aitravelplanner.itinerary.persistence.ItineraryLegRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryRepository;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.routing.application.JobRoutes;
import com.aitravelplanner.routing.application.RouteService;
import com.aitravelplanner.trip.domain.Trip;
import com.aitravelplanner.trip.application.TripService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Tính lại chặng nội thành của các ngày vừa sửa tay (TASK-033 FR-T033-1 → FR-T033-3). Đọc dữ liệu, gọi tuyến ngoài
 * giao dịch (không giữ khoá chuyến đi khi chờ mạng), rồi ghi trong giao dịch ngắn nếu {@code version} chưa đổi.
 */
@Service
public class ItineraryLegRecalculator {

    private static final Logger log = LoggerFactory.getLogger(ItineraryLegRecalculator.class);
    private static final String ROUTE_AVAILABLE = "available";
    private static final String ROUTE_UNAVAILABLE = "unavailable";

    /** Một hoạt động của ngày; {@code place} {@code null} khi không còn đọc được địa điểm. */
    public record Stop(UUID activityId, LocalTime start, LocalTime end, Place place) {
    }

    private record DayStops(UUID dayId, UUID destinationId, List<Stop> stops) {
    }

    private final TripService trips;
    private final TravelProfileService profiles;
    private final PlaceService places;
    private final CustomPlaces customPlaces;
    private final RouteService routes;
    private final ItineraryRepository itineraries;
    private final ItineraryDayRepository days;
    private final ItineraryActivityRepository activities;
    private final ItineraryLegRepository legs;
    private final TransactionTemplate tx;

    public ItineraryLegRecalculator(TripService trips, TravelProfileService profiles, PlaceService places,
                                    CustomPlaces customPlaces, RouteService routes,
                                    ItineraryRepository itineraries, ItineraryDayRepository days,
                                    ItineraryActivityRepository activities, ItineraryLegRepository legs,
                                    TransactionTemplate tx) {
        this.trips = trips;
        this.profiles = profiles;
        this.places = places;
        this.customPlaces = customPlaces;
        this.routes = routes;
        this.itineraries = itineraries;
        this.days = days;
        this.activities = activities;
        this.legs = legs;
        this.tx = tx;
    }

    /**
     * Tính và ghi chặng nội thành của {@code dayIds}. {@code false} khi lịch trình không còn ở {@code expectedVersion}
     * (đã có lần lưu mới hơn) — không ghi gì.
     */
    public boolean recalculate(AccountRef account, String tripId, int expectedVersion, Set<UUID> dayIds) {
        if (dayIds.isEmpty()) {
            return false;
        }
        Trip trip = trips.get(account, tripId);
        Optional<List<DayStops>> read = tx.execute(s -> readDays(trip, expectedVersion, dayIds));
        if (read == null || read.isEmpty()) {
            return false;
        }
        JobRoutes jobRoutes = routes.forJob(effectiveMode(trip));
        Map<UUID, List<ItineraryLegEntity.Values>> computed = new java.util.HashMap<>();
        for (DayStops d : read.get()) {
            computed.put(d.dayId(), legsOfDay(d.destinationId(), d.stops(), jobRoutes, routes));
        }
        Boolean written = tx.execute(s -> {
            Trip locked = trips.lockForEdit(account, tripId);
            ItineraryEntity itinerary = itineraries.findByTripId(locked.id()).orElse(null);
            if (itinerary == null || itinerary.getVersion() != expectedVersion) {
                return false;
            }
            legs.deleteIntracityByDayIdIn(computed.keySet());
            List<ItineraryLegEntity> rows = new ArrayList<>();
            computed.forEach((dayId, values) -> values.forEach(v -> rows.add(ItineraryLegEntity.of(dayId, v))));
            legs.saveAllAndFlush(rows);
            return true;
        });
        boolean ok = Boolean.TRUE.equals(written);
        log.info("itinerary legs recalculated tripId={} version={} days={} written={} routeCalls={}", trip.id(),
                expectedVersion, computed.size(), ok, jobRoutes.calls());
        return ok;
    }

    private Optional<List<DayStops>> readDays(Trip trip, int expectedVersion, Set<UUID> dayIds) {
        ItineraryEntity itinerary = itineraries.findByTripId(trip.id()).orElse(null);
        if (itinerary == null || itinerary.getVersion() != expectedVersion) {
            return Optional.empty();
        }
        List<ItineraryDayEntity> dayRows = days.findByItineraryIdOrderByDayIndexAsc(itinerary.getId()).stream()
                .filter(d -> dayIds.contains(d.getId()))
                .toList();
        Set<UUID> destinations = new HashSet<>();
        trip.destinations().forEach(s -> destinations.add(s.destinationId()));
        dayRows.forEach(d -> destinations.add(d.getDestinationId()));
        Map<UUID, Place> placeById = places.placesById(destinations);
        Map<UUID, Place> custom = customPlaces.ofTrip(trip.id());
        Map<UUID, List<Stop>> stopsByDay = new java.util.HashMap<>();
        for (ItineraryActivityEntity a : activities.findByDayIdInOrderByStartTimeAscEndTimeAsc(
                dayRows.stream().map(ItineraryDayEntity::getId).toList())) {
            stopsByDay.computeIfAbsent(a.getDayId(), k -> new ArrayList<>())
                    .add(new Stop(a.getId(), a.getStartTime(), a.getEndTime(), placeById.getOrDefault(a.getPlaceId(),
                            custom.get(a.getPlaceId()))));
        }
        return Optional.of(dayRows.stream()
                .map(d -> new DayStops(d.getId(), d.getDestinationId(), stopsByDay.getOrDefault(d.getId(), List.of())))
                .toList());
    }

    /** Phương tiện hiệu lực: của chuyến đi, không có ⇒ của hồ sơ du lịch Trưởng nhóm (như {@code PlanningInputFactory}). */
    private TransportMode effectiveMode(Trip trip) {
        if (trip.preferredTransport() != null) {
            return trip.preferredTransport();
        }
        var profile = profiles.get(new AccountRef(trip.accountId()));
        return profile == null ? null : profile.preferredTransport();
    }

    /**
     * Chặng nội thành của một ngày: hoạt động theo giờ, mỗi cặp liền kề một chặng — cùng quy tắc chọn phương tiện, nguồn,
     * đường vẽ với lúc tạo phương án (TASK-030, 031, 032). Cặp có địa điểm không đọc được ⇒ bỏ qua.
     */
    static List<ItineraryLegEntity.Values> legsOfDay(UUID destinationId, Collection<Stop> stops, JobRoutes jobRoutes,
                                                     RouteService routes) {
        List<Stop> sorted = stops.stream()
                .sorted(Comparator.comparing(Stop::start).thenComparing(Stop::end))
                .toList();
        List<ItineraryLegEntity.Values> out = new ArrayList<>();
        for (int k = 1; k < sorted.size(); k++) {
            Stop a = sorted.get(k - 1);
            Stop b = sorted.get(k);
            if (a.place() == null || b.place() == null) {
                continue;
            }
            JobRoutes.Leg leg = jobRoutes.leg(a.place(), b.place());
            RouteProfile profile = JobRoutes.profileOf(leg.mode());
            String polyline = leg.available() ? jobRoutes.polyline(a.place(), b.place()) : null;
            out.add(new ItineraryLegEntity.Values(UuidV7.next(), LegScope.INTRACITY.value(), a.activityId(),
                    b.activityId(), destinationId, destinationId, leg.mode().value(), leg.minutes(), leg.meters(),
                    null, routes.sourceName(profile), true, routes.sourceUpdatedAt(profile),
                    leg.available() ? ROUTE_AVAILABLE : ROUTE_UNAVAILABLE, polyline));
        }
        return out;
    }
}
