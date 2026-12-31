package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.time.ClockConfig;
import com.aitravelplanner.itinerary.application.ItineraryView;
import com.aitravelplanner.itinerary.application.SharedItineraryReader;
import com.aitravelplanner.place.api.dto.PhotoResponse;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place.Coordinates;
import com.aitravelplanner.place.domain.GeoDistance;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.application.TripDirectory;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Destination;
import com.aitravelplanner.trip.domain.Trip;
import com.aitravelplanner.trip.persistence.TripMemberStore;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Gợi ý nơi check-in ({@code community-api.md} v0.6 §2.12, TASK-187 FR-T187-1): nơi trong lịch hôm nay, nơi gần, nơi
 * khớp tên, chuyến nên gắn sẵn (TASK-220). Không ghi gì; vị trí và từ khoá không vào nhật ký.
 */
@Service
public class CheckInPlaceSuggestionService {

    static final int NEARBY_METERS = 2000;
    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 30;

    private final TripDirectory trips;
    private final TripService roles;
    private final SharedItineraryReader itineraries;
    private final PlaceService places;
    private final DestinationService destinations;
    private final Clock clock;

    public CheckInPlaceSuggestionService(TripDirectory trips, TripService roles, SharedItineraryReader itineraries,
                                         PlaceService places, DestinationService destinations, Clock clock) {
        this.trips = trips;
        this.roles = roles;
        this.itineraries = itineraries;
        this.places = places;
        this.destinations = destinations;
        this.clock = clock;
    }

    public Result suggest(AccountRef caller, JsonNode rawLocation, JsonNode rawQ, JsonNode rawLimit) {
        CheckInInput in = new CheckInInput();
        Coordinates location = in.location(rawLocation);
        String q = in.keyword(rawQ);
        int limit = in.limit(rawLimit, DEFAULT_LIMIT, MAX_LIMIT);
        in.rejectIfAny();

        Map<UUID, String> names = destinations.all().stream()
                .collect(Collectors.toMap(Destination::id, Destination::name));
        List<Suggestion> nearby = location == null ? List.of()
                : places.within(location, NEARBY_METERS, limit).stream()
                .map(n -> suggestion(n.place(), names, location, null, null)).toList();
        List<Suggestion> found = q == null ? List.of() : places.searchByName(q, limit).stream()
                .map(p -> suggestion(p, names, location, null, null)).toList();
        LocalDate today = LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE));
        List<Trip> ongoing = trips.ongoing(caller.id(), today);
        List<Suggestion> planned = today(ongoing, today, names, location, limit);
        return new Result(planned, nearby, found, suggestedTrip(caller, ongoing, planned, nearby));
    }

    /**
     * Chuyến đang đi mà người gọi gắn bài được (Trưởng nhóm, Người sửa): chuyến của nơi đầu trong lịch hôm nay, không có thì
     * chuyến đi qua điểm đến của nơi gần nhất (AC-KP-62.5).
     */
    private UUID suggestedTrip(AccountRef caller, List<Trip> ongoing, List<Suggestion> planned,
                               List<Suggestion> nearby) {
        if (ongoing.isEmpty()) {
            return null;
        }
        Map<UUID, TripMemberStore.Membership> mine = roles.memberships(caller, ongoing.stream().map(Trip::id).toList());
        List<Trip> editable = ongoing.stream().filter(t -> mine.containsKey(t.id())
                && mine.get(t.id()).role().canEditItinerary()).toList();
        return planned.stream().map(Suggestion::tripId)
                .filter(id -> editable.stream().anyMatch(t -> t.id().equals(id))).findFirst()
                .or(() -> nearby.stream().limit(1).flatMap(n -> editable.stream().filter(t -> t.destinations().stream()
                        .anyMatch(d -> d.destinationId().equals(n.destinationId())))).map(Trip::id).findFirst())
                .orElse(null);
    }

    /** Chuyến không đọc được lịch thì bỏ qua; nơi tự thêm hoặc đã ngừng dùng không có trong gợi ý. */
    private List<Suggestion> today(List<Trip> ongoing, LocalDate today, Map<UUID, String> names,
                                   Coordinates location, int limit) {
        Map<UUID, ItineraryView> views = itineraries.readAll(ongoing).views();
        List<Stop> stops = new ArrayList<>();
        for (Trip trip : ongoing) {
            ItineraryView view = views.get(trip.id());
            if (view == null) {
                continue;
            }
            view.days().stream().filter(d -> today.equals(d.date())).flatMap(d -> d.activities().stream())
                    .filter(a -> !a.place().origin().isCustom())
                    .forEach(a -> stops.add(new Stop(trip.id(), a.id(), a.startTime(), a.place().id())));
        }
        if (stops.isEmpty()) {
            return List.of();
        }
        stops.sort(Comparator.comparing(Stop::startTime));
        Map<UUID, Place> active = places.activePlaces(stops.stream().map(Stop::placeId).toList());
        Set<UUID> seen = new HashSet<>();
        return stops.stream().filter(st -> active.containsKey(st.placeId()) && seen.add(st.placeId())).limit(limit)
                .map(st -> suggestion(active.get(st.placeId()), names, location, st.tripId(), st.activityId()))
                .toList();
    }

    private static Suggestion suggestion(Place p, Map<UUID, String> names, Coordinates location, UUID tripId,
                                         UUID activityId) {
        Integer distance = location == null || p.coordinates() == null ? null
                : (int) (Math.round(GeoDistance.meters(location, p.coordinates()) / 10) * 10);
        return new Suggestion(p.id(), p.name(), p.type().value(), p.address(), p.destinationId(),
                names.get(p.destinationId()), distance, tripId, activityId, PhotoResponse.coverOf(p));
    }

    private record Stop(UUID tripId, UUID activityId, LocalTime startTime, UUID placeId) {
    }

    /** {@code PlaceSuggestion} (§3.16). */
    public record Suggestion(UUID placeId, String name, String type, String address, UUID destinationId,
                             String destinationName, Integer distanceMeters, UUID tripId, UUID activityId,
                             PhotoResponse coverPhoto) {
    }

    public record Result(List<Suggestion> todayPlaces, List<Suggestion> nearbyPlaces,
                         List<Suggestion> searchResults, UUID suggestedTripId) {
    }
}
